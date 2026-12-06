package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.enums.OrderInfoEnum;
import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.constant.ShopConstants;
import co.yixiang.yshop.framework.common.util.json.JsonUtils;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.order.controller.app.order.param.AppPayParam;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.WechatV3OrderStatusSourceDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.WechatV3PaymentDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderPaymentMapper;
import co.yixiang.yshop.module.order.enums.PayTypeEnum;
import co.yixiang.yshop.module.pay.v3.api.*;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.*;

/** Durable V3 payment intent and the callback/query convergence point. */
@Slf4j
@Service
public class WechatV3OrderPaymentService {
    private final WechatV3Gateway gateway;
    private final StoreOrderMapper orderMapper;
    private final WechatV3OrderPaymentMapper paymentMapper;
    private final MemberUserApi memberUserApi;
    private final AppStoreOrderService orderService;
    private final PlatformTransactionManager transactionManager;
    private final long queryDelayMs;

    public WechatV3OrderPaymentService(WechatV3Gateway gateway, StoreOrderMapper orderMapper,
                                      WechatV3OrderPaymentMapper paymentMapper, MemberUserApi memberUserApi,
                                      AppStoreOrderService orderService, PlatformTransactionManager transactionManager,
                                      @Value("${yshop.pay.wechat-v3.query-interval-ms:30000}") long queryDelayMs) {
        this.gateway = gateway;
        this.orderMapper = orderMapper;
        this.paymentMapper = paymentMapper;
        this.memberUserApi = memberUserApi;
        this.orderService = orderService;
        this.transactionManager = transactionManager;
        this.queryDelayMs = Math.max(1000L, queryDelayMs);
    }

    /** Suspend the legacy pay() transaction before freezing, committing, then calling the remote gateway. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public Map<String, Object> prepare(Long uid, AppPayParam param) {
        if (uid == null || uid <= 0 || param == null || !PayTypeEnum.WEIXIN.getValue().equals(param.getPaytype())
                || param.getConfirmedPayPrice() == null || param.getConfirmedPayPrice().signum() <= 0
                || param.getUni() == null || param.getUni().isBlank()) throw exception(PARAM_ERROR);
        if (!gateway.isEnabled()) throw exception(PARAM_ERROR);
        WechatMerchantIdentity identity = gateway.merchantIdentity();
        if (identity == null || blank(identity.appId()) || blank(identity.mchId())) throw exception(PARAM_ERROR);

        TransactionTemplate tx = transactionTemplate();
        Prepared prepared = tx.execute(status -> freezeIntent(uid, param, identity));
        if (prepared == null) throw exception(ORDER_STATUS_ERROR);
        if (prepared.expired()) {
            cancelPendingOrder(param.getUni(), uid);
            throw exception(ORDER_STATUS_ERROR);
        }
        if (prepared.prepayWindowTooShort()) throw exception(ORDER_STATUS_ERROR);
        if (prepared.parameters() != null) return response(prepared.parameters());

        WechatJsapiPayParameters parameters;
        try {
            parameters = gateway.prepay(new WechatJsapiPayRequest(identity.appId(), identity.mchId(),
                    prepared.payment().getOutTradeNo(), prepared.payment().getAmountFen(), "CNY",
                    "上水RIVER订单", prepared.openid(),
                    prepared.payment().getExpiresAt().atZone(ZoneId.of("Asia/Shanghai")).toOffsetDateTime()));
            validateParameters(parameters, identity);
        } catch (RuntimeException failure) {
            scheduleRetry(prepared.payment().getId(), "PREPAY_UNKNOWN", errorCode(failure));
            throw exception(ORDER_STATUS_ERROR);
        }

        String parametersJson = JsonUtils.toJsonString(parameters);
        TransactionTemplate resultTx = transactionTemplate();
        Integer updated = resultTx.execute(status -> paymentMapper.updatePrepayResult(
                updatePrepay(prepared.payment(), parametersJson, null, "WAITING_PAYMENT")));
        if (updated == null || updated == 0) {
            WechatV3PaymentDO current = paymentMapper.getByOrder(param.getUni());
            if (current == null || !"PAID".equals(current.getStatus())) throw exception(ORDER_STATUS_ERROR);
            throw exception(ORDER_PAY_FINISH);
        }
        return response(parameters);
    }

    private Prepared freezeIntent(Long uid, AppPayParam param, WechatMerchantIdentity identity) {
        StoreOrderDO order = lockOrder(param.getUni());
        if (order == null || !Objects.equals(uid, order.getUid())) throw exception(STORE_ORDER_NOT_EXISTS);
        long amountFen = exactFen(order.getPayPrice());
        if (amountFen <= 0 || param.getConfirmedPayPrice().compareTo(order.getPayPrice()) != 0
                || !Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_0.getValue())
                || !Objects.equals(order.getStatus(), OrderInfoEnum.STATUS_0.getValue())
                || !Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_0.getValue())
                || !Objects.equals(order.getIsSystemDel(), ShopCommonEnum.DELETE_0.getValue())
                || "DRINK_CARD".equals(order.getPayAsset())) throw exception(ORDER_STATUS_ERROR);
        if (order.getPayType() != null && !order.getPayType().isBlank()
                && !PayTypeEnum.WEIXIN.getValue().equals(order.getPayType())) throw exception(ORDER_STATUS_ERROR);
        String verifiedOpenId = memberUserApi.getVerifiedRoutineOpenId(uid);
        if (blank(verifiedOpenId)) throw exception(WECHAT_MINI_LOGIN_REQUIRED);
        String payerOpenidHash = hashOpenId(verifiedOpenId);

        WechatV3PaymentDO payment = paymentMapper.lockByOrder(order.getOrderId());
        if (payment != null) {
            if (!payment.getAppId().equals(identity.appId()) || !payment.getMchId().equals(identity.mchId())
                    || payment.getAmountFen() != amountFen || !"CNY".equals(payment.getCurrency())) {
                throw exception(ORDER_STATUS_ERROR);
            }
            if (!constantTimeHashEquals(payment.getPayerOpenidHash(), payerOpenidHash)) {
                throw exception(WECHAT_PAYER_IDENTITY_MISMATCH);
            }
            if ("PAID".equals(payment.getStatus())) throw exception(ORDER_PAY_FINISH);
            if ("CLOSED".equals(payment.getStatus())) throw exception(ORDER_STATUS_ERROR);
            LocalDateTime frozenDeadline = paymentDeadline(order);
            if (payment.getExpiresAt() == null || !payment.getExpiresAt().equals(frozenDeadline)) {
                throw exception(ORDER_STATUS_ERROR);
            }
            LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
            if (!now.isBefore(payment.getExpiresAt())) {
                return new Prepared(payment, verifiedOpenId, null, true, false);
            }
            if ("WAITING_PAYMENT".equals(payment.getStatus()) && payment.getJsapiParameters() != null) {
                WechatJsapiPayParameters saved = JsonUtils.parseObject(payment.getJsapiParameters(), WechatJsapiPayParameters.class);
                validateParameters(saved, identity);
                return new Prepared(payment, verifiedOpenId, saved, false, false);
            }
            if (!List.of("PREPAY_REQUESTED", "PREPAY_UNKNOWN", "WAITING_PAYMENT").contains(payment.getStatus())) {
                throw exception(ORDER_STATUS_ERROR);
            }
            if (Duration.between(now, payment.getExpiresAt()).compareTo(Duration.ofMinutes(1)) < 0) {
                return new Prepared(payment, verifiedOpenId, null, false, true);
            }
        } else {
            LocalDateTime expiresAt = paymentDeadline(order);
            LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
            if (Duration.between(now, expiresAt).compareTo(Duration.ofMinutes(1)) < 0) {
                throw exception(ORDER_STATUS_ERROR);
            }
            payment = new WechatV3PaymentDO();
            payment.setOrderId(order.getOrderId());
            payment.setOutTradeNo(UUID.randomUUID().toString().replace("-", ""));
            payment.setAppId(identity.appId());
            payment.setMchId(identity.mchId());
            payment.setPayerOpenidHash(payerOpenidHash);
            payment.setAmountFen(amountFen);
            payment.setCurrency("CNY");
            payment.setStatus("PREPAY_REQUESTED");
            payment.setExpiresAt(expiresAt);
            payment.setNextQueryAt(LocalDateTime.now().plusNanos(queryDelayMs * 1_000_000L));
            if (paymentMapper.insert(payment) != 1) throw exception(ORDER_STATUS_ERROR);
        }

        order.setPayType(PayTypeEnum.WEIXIN.getValue());
        order.setOutTradeNo("WV3:" + payment.getOutTradeNo());
        orderMapper.updateById(order);
        if (payment.getId() == null) payment = paymentMapper.lockByOrder(order.getOrderId());
        return new Prepared(payment, verifiedOpenId, null, false, false);
    }

    private static String hashOpenId(String openid) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(openid.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    private static boolean constantTimeHashEquals(String stored, String current) {
        return stored != null && MessageDigest.isEqual(stored.getBytes(StandardCharsets.US_ASCII),
                current.getBytes(StandardCharsets.US_ASCII));
    }

    public void applyPaymentFact(WechatPaymentFact fact) {
        applyPaymentFact(fact, null);
    }

    private void applyPaymentFact(WechatPaymentFact fact, Long cancellationUid) {
        transactionTemplate().executeWithoutResult(status -> applyPaymentFactInTransaction(fact, cancellationUid));
    }

    private void applyPaymentFactInTransaction(WechatPaymentFact fact, Long cancellationUid) {
        if (fact == null || blank(fact.outTradeNo())) throw exception(PARAM_ERROR);
        WechatV3PaymentDO first = paymentMapper.getByOutTradeNo(fact.outTradeNo());
        if (first == null) throw exception(STORE_ORDER_NOT_EXISTS);
        StoreOrderDO order = lockOrder(first.getOrderId());
        WechatV3PaymentDO payment = paymentMapper.lockByOutTradeNo(fact.outTradeNo());
        if (payment == null || (order != null && !Objects.equals(payment.getOrderId(), order.getOrderId()))) throw exception(ORDER_STATUS_ERROR);
        validatePaymentFact(payment, fact);

        if ("PAID".equals(payment.getStatus())) {
            if (!"SUCCESS".equals(fact.tradeState()) || !Objects.equals(payment.getTransactionId(), fact.transactionId())) {
                throw exception(ORDER_STATUS_ERROR);
            }
            if (order == null) {
                payment.setStatus("MANUAL_REVIEW_REQUIRED");
                payment.setNextQueryAt(null);
                payment.setLastErrorCode("PAID_ORDER_MISSING");
                if (paymentMapper.updateFact(payment) != 1) throw exception(ORDER_STATUS_ERROR);
                return;
            }
            if (!Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_1.getValue())
                    || !PayTypeEnum.WEIXIN.getValue().equals(order.getPayType())) throw exception(ORDER_STATUS_ERROR);
            return;
        }

        if ("MANUAL_REVIEW_REQUIRED".equals(payment.getStatus())) {
            if ("SUCCESS".equals(fact.tradeState()) && Objects.equals(payment.getTransactionId(), fact.transactionId())) return;
            throw exception(ORDER_STATUS_ERROR);
        }

        if (order == null && "CLOSED".equals(fact.tradeState())) {
            if ("CLOSED".equals(payment.getStatus())) return;
            payment.setStatus("MANUAL_REVIEW_REQUIRED");
            payment.setNextQueryAt(null);
            payment.setLastErrorCode("CLOSED_ORDER_MISSING");
            if (paymentMapper.updateFact(payment) != 1) throw exception(ORDER_STATUS_ERROR);
            return;
        }
        if (order == null) {
            if (!"SUCCESS".equals(fact.tradeState())) throw exception(STORE_ORDER_NOT_EXISTS);
            payment.setStatus("MANUAL_REVIEW_REQUIRED");
            payment.setTransactionId(fact.transactionId());
            payment.setSuccessTime(fact.successTime().atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime());
            payment.setNextQueryAt(null);
            payment.setLastErrorCode("ORDER_MISSING_AFTER_PAYMENT");
            if (paymentMapper.updateFact(payment) != 1) throw exception(ORDER_STATUS_ERROR);
            return;
        }
        if ("CLOSED".equals(payment.getStatus())) {
            if ("CLOSED".equals(fact.tradeState())) {
                if (!Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_0.getValue())) {
                    throw exception(ORDER_STATUS_ERROR);
                }
                orderService.cancelOrderAfterWechatV3Closed(order.getOrderId(), cancellationUid);
                return;
            }
            if (!"SUCCESS".equals(fact.tradeState())) throw exception(ORDER_STATUS_ERROR);
                payment.setStatus("MANUAL_REVIEW_REQUIRED");
                payment.setTransactionId(fact.transactionId());
                payment.setSuccessTime(fact.successTime().atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime());
                payment.setNextQueryAt(null);
                payment.setLastErrorCode("SUCCESS_AFTER_CLOSED");
                if (paymentMapper.updateFact(payment) != 1) throw exception(ORDER_STATUS_ERROR);
                return;
        }

        if ("SUCCESS".equals(fact.tradeState())) {
            if ("CLOSED".equals(payment.getStatus()) || !Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_0.getValue())
                    || !PayTypeEnum.WEIXIN.getValue().equals(order.getPayType())
                    || !Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_0.getValue())) {
                throw exception(ORDER_STATUS_ERROR);
            }
            payment.setStatus("PAID");
            payment.setTransactionId(fact.transactionId());
            if (fact.successTime() == null) throw exception(ORDER_STATUS_ERROR);
            payment.setSuccessTime(fact.successTime().atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime());
            payment.setNextQueryAt(null);
            payment.setLastErrorCode(null);
            if (paymentMapper.updateFact(payment) != 1) throw exception(ORDER_STATUS_ERROR);
            orderService.paySuccessNoticeV3(order.getOrderId(), fact);
        } else if ("CLOSED".equals(fact.tradeState())) {
            if (!Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_0.getValue())) {
                throw exception(ORDER_STATUS_ERROR);
            }
            payment.setStatus("CLOSED");
            payment.setNextQueryAt(null);
            payment.setLastErrorCode(null);
            if (paymentMapper.updateFact(payment) != 1) throw exception(ORDER_STATUS_ERROR);
            orderService.cancelOrderAfterWechatV3Closed(order.getOrderId(), cancellationUid);
        } else if (List.of("NOTPAY", "USERPAYING", "PAYERROR", "REVOKED").contains(fact.tradeState())) {
            payment.setStatus("WAITING_PAYMENT");
            payment.setNextQueryAt(LocalDateTime.now().plusNanos(queryDelayMs * 1_000_000L));
            payment.setLastErrorCode(null);
            if (paymentMapper.updateFact(payment) != 1) throw exception(ORDER_STATUS_ERROR);
        } else {
            throw exception(ORDER_STATUS_ERROR);
        }
    }

    public boolean hasPersistentPayment(String orderId) {
        return orderId != null && paymentMapper.getByOrder(orderId) != null;
    }

    /** Owner-scoped recovery proof for a client that lost its local pending-payment attempt. */
    public Map<String, Object> paymentStatus(String orderId, Long uid) {
        if (blank(orderId) || uid == null || uid <= 0) throw exception(PARAM_ERROR);
        WechatV3OrderStatusSourceDO order = orderMapper.selectWechatV3StatusSource(orderId, uid);
        if (order == null) throw exception(STORE_ORDER_NOT_EXISTS);
        WechatV3PaymentDO payment = paymentMapper.getByOrder(orderId);
        boolean matchingV3 = payment != null && order.getOutTradeNo() != null
                && Objects.equals(order.getOutTradeNo(), "WV3:" + payment.getOutTradeNo());
        String state = "PENDING";
        boolean orderGone = Boolean.TRUE.equals(order.getDeleted())
                || Integer.valueOf(1).equals(order.getCancelStatus());
        if (matchingV3 && "CLOSED".equals(payment.getStatus()) && orderGone
                && Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_0.getValue())) {
            state = "CLOSED";
        } else if (matchingV3 && "PAID".equals(payment.getStatus())
                && Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_1.getValue())) {
            state = "PAID";
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("paymentStatusVersion", 1);
        result.put("orderId", order.getOrderId());
        result.put("uid", order.getUid());
        result.put("shopId", order.getShopId());
        result.put("payAsset", order.getPayAsset());
        result.put("state", state);
        return result;
    }

    public boolean canCancel(String orderId) {
        StoreOrderDO order = orderMapper.selectOne(new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getOrderId, orderId));
        boolean markedV3 = order != null && order.getOutTradeNo() != null && order.getOutTradeNo().startsWith("WV3:");
        if (!gateway.isEnabled() && !markedV3) return true;
        WechatV3PaymentDO payment = paymentMapper.getByOrder(orderId);
        return payment != null && "CLOSED".equals(payment.getStatus());
    }

    /** Query and, only for NOTPAY, close the frozen merchant order; a second query decides whether assets may return. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void cancelPendingOrder(String orderId, Long uid) {
        if (blank(orderId) || (uid != null && uid <= 0)) throw exception(PARAM_ERROR);
        StoreOrderDO order = orderMapper.selectOne(new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getOrderId, orderId));
        if (order == null) {
            if (uid == null) return;
            throw exception(STORE_ORDER_NOT_EXISTS);
        }
        if ((uid != null && !Objects.equals(uid, order.getUid()))
                || !Objects.equals(order.getPaid(), OrderInfoEnum.PAY_STATUS_0.getValue())) {
            if (uid == null) return;
            throw exception(ORDER_NOT_CANCEL);
        }
        WechatV3PaymentDO payment = paymentMapper.getByOrder(orderId);
        boolean markedV3 = order.getOutTradeNo() != null && order.getOutTradeNo().startsWith("WV3:");
        if (payment == null || !markedV3 || !Objects.equals(order.getOutTradeNo(), "WV3:" + payment.getOutTradeNo())) {
            throw exception(ORDER_STATUS_ERROR);
        }
        if ("CLOSED".equals(payment.getStatus())) {
            orderService.cancelOrderAfterWechatV3Closed(orderId, uid);
            return;
        }
        if (!gateway.isEnabled() || payment.getExpiresAt() == null) throw exception(ORDER_STATUS_ERROR);
        if (uid == null && LocalDateTime.now(ZoneId.of("Asia/Shanghai")).isBefore(payment.getExpiresAt())) return;

        WechatPaymentQuery request = new WechatPaymentQuery(payment.getAppId(), payment.getMchId(), payment.getOutTradeNo());
        WechatPaymentFact first;
        try {
            first = gateway.query(request);
            applyPaymentFact(first, uid);
        } catch (RuntimeException failure) {
            scheduleRetry(payment.getId(), "WAITING_PAYMENT", errorCode(failure));
            if (uid != null) throw exception(ORDER_STATUS_ERROR);
            log.warn("Wechat V3 order cancellation query deferred; errorCode={}", errorCode(failure));
            return;
        }
        if ("CLOSED".equals(first.tradeState())) return;
        if ("SUCCESS".equals(first.tradeState())) {
            if (uid != null) throw exception(ORDER_NOT_CANCEL);
            return;
        }
        if (!"NOTPAY".equals(first.tradeState())) {
            if (uid != null) throw exception(ORDER_NOT_CANCEL);
            return;
        }

        try {
            gateway.close(request);
        } catch (RuntimeException closeFailure) {
            // A close timeout is ambiguous. The signed query below is the only authority for local release.
            log.warn("Wechat V3 order close deferred; errorCode={}", errorCode(closeFailure));
        }
        WechatPaymentFact finalFact;
        try {
            finalFact = gateway.query(request);
            applyPaymentFact(finalFact, uid);
        } catch (RuntimeException failure) {
            scheduleRetry(payment.getId(), "WAITING_PAYMENT", errorCode(failure));
            if (uid != null) throw exception(ORDER_STATUS_ERROR);
            log.warn("Wechat V3 final order query deferred; errorCode={}", errorCode(failure));
            return;
        }
        if (uid != null && !"CLOSED".equals(finalFact.tradeState())) {
            if ("SUCCESS".equals(finalFact.tradeState())) throw exception(ORDER_NOT_CANCEL);
            throw exception(ORDER_NOT_CANCEL);
        }
    }

    @Scheduled(fixedDelayString = "${yshop.pay.wechat-v3.query-interval-ms:30000}")
    public void queryDuePayments() {
        if (!gateway.isEnabled()) return;
        for (WechatV3PaymentDO payment : paymentMapper.selectDue(LocalDateTime.now(), 50)) {
            try {
                WechatPaymentQuery request = new WechatPaymentQuery(payment.getAppId(), payment.getMchId(), payment.getOutTradeNo());
                WechatPaymentFact fact = gateway.query(request);
                applyPaymentFact(fact);
                if ("NOTPAY".equals(fact.tradeState()) && payment.getExpiresAt() != null
                        && !LocalDateTime.now(ZoneId.of("Asia/Shanghai")).isBefore(payment.getExpiresAt())) {
                    try {
                        gateway.close(request);
                    } catch (RuntimeException closeFailure) {
                        log.warn("Wechat V3 expired order close deferred; errorCode={}", errorCode(closeFailure));
                    }
                    WechatPaymentFact finalFact = gateway.query(request);
                    applyPaymentFact(finalFact);
                }
            } catch (RuntimeException failure) {
                scheduleRetry(payment.getId(), "PREPAY_UNKNOWN".equals(payment.getStatus()) ? "PREPAY_UNKNOWN" : "WAITING_PAYMENT",
                        errorCode(failure));
                log.warn("Wechat V3 order query deferred; errorCode={}", errorCode(failure));
            }
        }
    }

    private void validatePaymentFact(WechatV3PaymentDO payment, WechatPaymentFact fact) {
        if (!Objects.equals(payment.getOutTradeNo(), fact.outTradeNo())
                || !Objects.equals(payment.getAppId(), fact.appId())
                || !Objects.equals(payment.getMchId(), fact.mchId())
                || payment.getAmountFen() == null || payment.getAmountFen() <= 0
                || !"CNY".equals(payment.getCurrency())) throw exception(ORDER_STATUS_ERROR);
        boolean terminalUnpaidFact = "NOTPAY".equals(fact.tradeState()) || "CLOSED".equals(fact.tradeState());
        Long amountTotalFen = fact.amountTotalFen();
        String currency = fact.currency();
        if ((amountTotalFen != null && !Objects.equals(payment.getAmountFen(), amountTotalFen))
                || (currency != null && !"CNY".equals(currency))
                || (!terminalUnpaidFact && (amountTotalFen == null || blank(currency)))) {
            throw exception(ORDER_STATUS_ERROR);
        }
        if ("SUCCESS".equals(fact.tradeState()) && (blank(fact.transactionId()) || fact.successTime() == null)) {
            throw exception(ORDER_STATUS_ERROR);
        }
    }

    private void scheduleRetry(Long id, String status, String code) {
        TransactionTemplate tx = transactionTemplate();
        tx.executeWithoutResult(state -> paymentMapper.scheduleRetry(id,
                status, LocalDateTime.now().plusNanos(queryDelayMs * 1_000_000L), safeErrorCode(code)));
    }

    private StoreOrderDO lockOrder(String orderId) {
        return orderMapper.selectOne(new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getOrderId, orderId).last("FOR UPDATE"));
    }

    private LocalDateTime paymentDeadline(StoreOrderDO order) {
        if (order.getCreateTime() == null) throw exception(ORDER_STATUS_ERROR);
        return order.getCreateTime().plusMinutes(ShopConstants.ORDER_OUTTIME_UNPAY);
    }

    private TransactionTemplate transactionTemplate() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return tx;
    }

    private WechatV3PaymentDO updatePrepay(WechatV3PaymentDO payment, String parameters, String error, String status) {
        payment.setStatus(status);
        payment.setJsapiParameters(parameters);
        payment.setNextQueryAt(LocalDateTime.now().plusNanos(queryDelayMs * 1_000_000L));
        payment.setLastErrorCode(safeErrorCode(error));
        return payment;
    }

    private void validateParameters(WechatJsapiPayParameters parameters, WechatMerchantIdentity identity) {
        if (parameters == null || !Objects.equals(identity.appId(), parameters.appId())
                || blank(parameters.timeStamp()) || blank(parameters.nonceStr())
                || blank(parameters.packageValue()) || !parameters.packageValue().startsWith("prepay_id=")
                || !"RSA".equalsIgnoreCase(parameters.signType()) || blank(parameters.paySign())) {
            throw exception(ORDER_STATUS_ERROR);
        }
    }

    private Map<String, Object> response(WechatJsapiPayParameters parameters) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("payment_version", 3);
        result.put("trade_type", "JSAPI");
        result.put("data", parameters);
        return result;
    }

    private long exactFen(BigDecimal amount) {
        try {
            if (amount == null || amount.signum() <= 0) throw exception(PARAM_ERROR);
            return amount.movePointRight(2).longValueExact();
        } catch (ArithmeticException invalid) {
            throw exception(PARAM_ERROR);
        }
    }

    private boolean blank(String value) { return value == null || value.isBlank(); }

    private String errorCode(RuntimeException failure) {
        return failure == null ? "unknown" : failure.getClass().getSimpleName();
    }

    private String safeErrorCode(String value) {
        if (value == null || value.isBlank()) return null;
        return value.length() <= 64 ? value.replaceAll("[^A-Za-z0-9_.-]", "_") : "gateway_error";
    }

    private record Prepared(WechatV3PaymentDO payment, String openid, WechatJsapiPayParameters parameters,
                            boolean expired, boolean prepayWindowTooShort) { }
}
