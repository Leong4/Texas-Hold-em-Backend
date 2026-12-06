package co.yixiang.yshop.module.order.service.recharge;

import co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil;
import co.yixiang.yshop.framework.common.util.json.JsonUtils;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.order.dal.dataobject.recharge.RechargeOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.recharge.RechargeOrderMapper;
import co.yixiang.yshop.module.member.dal.dataobject.userbill.UserBillDO;
import co.yixiang.yshop.module.pay.v3.api.WechatJsapiPayParameters;
import co.yixiang.yshop.module.pay.v3.api.WechatJsapiPayRequest;
import co.yixiang.yshop.module.pay.v3.api.WechatMerchantIdentity;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentFact;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentQuery;
import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;

/**
 * #033 酒馆余额充值（金额全链路分运算；RC 前缀 out_trade_no；入账幂等）。
 * 单生命周期：create 即 prepay（失败 CLOSED，可重新创建）；回调/查单双通道入账，重复通知幂等。
 */
@Slf4j
@Service
public class MemberRechargeService {

    public static final String OUT_TRADE_PREFIX = "RC";
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    /** 档位（分）：50/100/200/500 元；自定义 1–2000 元。 */
    private static final List<Long> PRESET_AMOUNT_FEN = List.of(5000L, 10000L, 20000L, 50000L);
    private static final long MIN_FEN = 100L;
    private static final long MAX_FEN = 200_000L;

    private final WechatV3Gateway gateway;
    private final RechargeOrderMapper rechargeOrders;
    private final MemberUserApi memberUserApi;
    private final MemberUserService memberUserService;
    private final UserBillService billService;
    private final PlatformTransactionManager transactionManager;
    private final long queryDelayMs;
    /** 单机内存节流：同单 5s 内重复查单直接回缓存状态。 */
    private final Map<Long, Long> lastStatusQueryAt = new ConcurrentHashMap<>();

    public MemberRechargeService(WechatV3Gateway gateway, RechargeOrderMapper rechargeOrders,
                                 MemberUserApi memberUserApi, MemberUserService memberUserService,
                                 UserBillService billService, PlatformTransactionManager transactionManager,
                                 @Value("${yshop.pay.wechat-v3.query-interval-ms:30000}") long queryDelayMs) {
        this.gateway = gateway;
        this.rechargeOrders = rechargeOrders;
        this.memberUserApi = memberUserApi;
        this.memberUserService = memberUserService;
        this.billService = billService;
        this.transactionManager = transactionManager;
        this.queryDelayMs = Math.max(1000L, queryDelayMs);
    }

    private TransactionTemplate tx() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    public List<Long> presetAmounts() {
        return PRESET_AMOUNT_FEN;
    }

    /** 创建充值单并 JSAPI 下单；返回小程序 wx.requestPayment 参数与单号。 */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Map<String, Object> create(Long uid, Long amountFen) {
        if (uid == null || uid <= 0) throw exception(BAD_REQUEST);
        if (amountFen == null || amountFen < MIN_FEN || amountFen > MAX_FEN || amountFen % 100 != 0) {
            throw exception(BAD_REQUEST, "充值金额须为 1–2000 元的整数元");
        }
        if (!gateway.isEnabled()) throw exception(BAD_REQUEST, "支付未配置，暂时无法充值");
        WechatMerchantIdentity identity = gateway.merchantIdentity();
        String openid = memberUserApi.getVerifiedRoutineOpenId(uid);
        if (openid == null || openid.isBlank()) throw exception(BAD_REQUEST, "登录状态已失效，请重新登录后再充值");

        RechargeOrderDO order = new RechargeOrderDO();
        order.setUid(uid);
        order.setAmountFen(amountFen);
        order.setStatus("CREATED");
        rechargeOrders.insert(order);
        order.setOutTradeNo(OUT_TRADE_PREFIX + order.getId());
        rechargeOrders.updateById(order);

        WechatJsapiPayParameters parameters;
        try {
            parameters = gateway.prepay(new WechatJsapiPayRequest(identity.appId(), identity.mchId(),
                    order.getOutTradeNo(), amountFen, "CNY", "上水RIVER余额充值", openid,
                    LocalDateTime.now(ZONE).plusMinutes(30).atOffset(ZONE.getRules().getOffset(LocalDateTime.now(ZONE)))));
        } catch (RuntimeException failure) {
            closeQuietly(order.getId());
            log.warn("[recharge] prepay failed: rechargeId={}, category={}", order.getId(),
                    failure.getClass().getSimpleName());
            throw exception(BAD_REQUEST, "支付下单失败，请稍后重试");
        }
        String parametersJson = JsonUtils.toJsonString(parameters);
        rechargeOrders.update(null, Wrappers.<RechargeOrderDO>lambdaUpdate()
                .set(RechargeOrderDO::getUpdater, parametersJson == null ? "" : "jsapi")
                .eq(RechargeOrderDO::getId, order.getId()));
        return Map.of(
                "rechargeId", order.getId(),
                "outTradeNo", order.getOutTradeNo(),
                "amountFen", amountFen,
                "payment", JsonUtils.parseObject(parametersJson, Map.class));
    }

    /** 回调入账（幂等）：微信重试与并发通知均安全；入账+流水+单状态同事务。 */
    public boolean applyPaymentFact(WechatPaymentFact fact) {
        if (fact == null || fact.outTradeNo() == null || !fact.outTradeNo().startsWith(OUT_TRADE_PREFIX)) {
            return false;
        }
        Boolean applied = tx().execute(status -> {
            RechargeOrderDO order = rechargeOrders.lockByOutTradeNo(fact.outTradeNo());
            if (order == null) {
                log.warn("[recharge] callback for unknown outTradeNo={}", fact.outTradeNo());
                return Boolean.TRUE; // 非本体系单据：吞掉避免微信无限重试
            }
            if (!"SUCCESS".equals(paymentStateOf(fact))) {
                log.warn("[recharge] callback non-success state={}, outTradeNo={}", paymentStateOf(fact), fact.outTradeNo());
                return Boolean.TRUE;
            }
            if (!Objects.equals(order.getAmountFen(), fact.amountTotalFen())
                    || !"CNY".equals(fact.currency()) || fact.transactionId() == null || fact.successTime() == null) {
                log.warn("[recharge] callback fact mismatch: outTradeNo={}, amountFen={}, orderFen={}",
                        fact.outTradeNo(), fact.amountTotalFen(), order.getAmountFen());
                throw ServiceExceptionUtil.exception0(BAD_REQUEST.getCode(), "充值回调金额不符");
            }
            if (!"CREATED".equals(order.getStatus())) return Boolean.TRUE; // 幂等：已入账/已关
            BigDecimal after = memberUserService.incMoneyAndReturn(order.getUid(), BigDecimal.valueOf(order.getAmountFen(), 2));
            UserBillDO bill = new UserBillDO();
            bill.setUid(order.getUid());
            bill.setLinkId(String.valueOf(order.getId()));
            bill.setPm(1);
            bill.setTitle("余额充值");
            bill.setCategory("now_money");
            bill.setType("recharge");
            bill.setNumber(BigDecimal.valueOf(order.getAmountFen(), 2));
            bill.setBalance(after);
            bill.setMark("微信充值 单号 " + order.getOutTradeNo());
            bill.setStatus(1);
            billService.save(bill);
            rechargeOrders.update(null, Wrappers.<RechargeOrderDO>lambdaUpdate()
                    .set(RechargeOrderDO::getStatus, "PAID")
                    .set(RechargeOrderDO::getTransactionId, fact.transactionId())
                    .set(RechargeOrderDO::getPaidTime, fact.successTime().atZoneSameInstant(ZONE).toLocalDateTime())
                    .eq(RechargeOrderDO::getId, order.getId())
                    .eq(RechargeOrderDO::getStatus, "CREATED"));
            log.info("[recharge] credited: rechargeId={}, uid={}, fen={}", order.getId(), order.getUid(), order.getAmountFen());
            return Boolean.TRUE;
        });
        return Boolean.TRUE.equals(applied);
    }

    /** 查单兜底入账（前端支付完成后调用）；5s 内存节流防连点。 */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Map<String, Object> status(Long uid, Long rechargeId) {
        Long now = System.currentTimeMillis();
        Long last = lastStatusQueryAt.get(rechargeId);
        if (last != null && now - last < 5000) {
            RechargeOrderDO cached = rechargeOrders.selectById(rechargeId);
            return stateOf(cached, uid);
        }
        lastStatusQueryAt.put(rechargeId, now);
        RechargeOrderDO order = rechargeOrders.selectByIdAndUid(rechargeId, uid);
        if (order == null) throw exception(BAD_REQUEST, "充值单不存在");
        if ("CREATED".equals(order.getStatus()) && gateway.isEnabled()) {
            try {
                WechatPaymentFact fact = gateway.query(new WechatPaymentQuery(
                        gateway.merchantIdentity().appId(), gateway.merchantIdentity().mchId(), order.getOutTradeNo()));
                if (fact != null && "SUCCESS".equals(paymentStateOf(fact))) {
                    applyPaymentFact(fact);
                }
            } catch (RuntimeException queryFailure) {
                log.warn("[recharge] status query deferred: rechargeId={}, category={}",
                        rechargeId, queryFailure.getClass().getSimpleName());
            }
        }
        return stateOf(rechargeOrders.selectById(rechargeId), uid);
    }

    private Map<String, Object> stateOf(RechargeOrderDO order, Long uid) {
        if (order == null || !Objects.equals(order.getUid(), uid)) throw exception(BAD_REQUEST, "充值单不存在");
        return Map.of("rechargeId", order.getId(), "status", order.getStatus(),
                "amountFen", order.getAmountFen(), "outTradeNo", order.getOutTradeNo());
    }

    private static String paymentStateOf(WechatPaymentFact fact) {
        return fact == null ? null : fact.tradeState();
    }

    private void closeQuietly(Long rechargeId) {
        try {
            rechargeOrders.update(null, Wrappers.<RechargeOrderDO>lambdaUpdate()
                    .set(RechargeOrderDO::getStatus, "CLOSED")
                    .eq(RechargeOrderDO::getId, rechargeId)
                    .eq(RechargeOrderDO::getStatus, "CREATED"));
        } catch (RuntimeException ignored) {
            // 关单失败无害：CREATED 单不会被入账之外的路径消费
        }
    }
}
