package co.yixiang.yshop.module.order.service.storeorder;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import co.yixiang.yshop.framework.common.constant.ShopConstants;
import co.yixiang.yshop.framework.common.enums.OrderInfoEnum;
import co.yixiang.yshop.framework.common.enums.PayIdEnum;
import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.exception.ErrorCode;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.framework.tenant.core.context.TenantContextHolder;
import co.yixiang.yshop.module.member.controller.admin.user.vo.UserRespVO;
import co.yixiang.yshop.module.member.convert.user.UserConvert;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.dal.mysql.user.MemberUserMapper;
import co.yixiang.yshop.module.member.enums.BillDetailEnum;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.message.mq.producer.WeixinNoticeProducer;
import co.yixiang.yshop.module.message.redismq.msg.OrderMsg;
import co.yixiang.yshop.module.order.controller.admin.storeorder.vo.*;
import co.yixiang.yshop.module.order.convert.storeorder.StoreOrderConvert;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderRefundLogDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeordercartinfo.StoreOrderCartInfoDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderRefundLogMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeordercartinfo.StoreOrderCartInfoMapper;
import co.yixiang.yshop.module.order.enums.OrderLogEnum;
import co.yixiang.yshop.module.order.enums.StoreOrderStatusCode;
import co.yixiang.yshop.framework.common.enums.OrderInfoEnum;
import co.yixiang.yshop.module.order.enums.PayTypeEnum;
import co.yixiang.yshop.module.order.enums.UpdateOrderEnum;
import co.yixiang.yshop.module.order.service.storeorderstatus.StoreOrderStatusService;
import co.yixiang.yshop.module.product.service.storeproduct.AppStoreProductService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.egzosn.pay.common.bean.RefundOrder;
import com.egzosn.pay.common.bean.RefundResult;
import com.egzosn.pay.spring.boot.core.PayServiceManager;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBlockingDeque;
import org.redisson.api.RDelayedQueue;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.validation.annotation.Validated;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collection;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST;
import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.USER_NOT_EXISTS;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.*;

/**
 * 订单 Service 实现类
 *
 * @author yshop
 */
@Slf4j
@Service
@Validated
public class StoreOrderServiceImpl implements StoreOrderService {

    @Resource
    private StoreOrderMapper storeOrderMapper;
    @Resource
    private MemberUserMapper memberUserMapper;
    @Resource
    private StoreOrderCartInfoMapper storeOrderCartInfoMapper;
    @Resource
    private StoreOrderStatusService storeOrderStatusService;
    @Resource
    private AppStoreOrderService appStoreOrderService;
    @Resource
    private MemberUserService userService;
    @Resource
    private WeixinNoticeProducer weixinNoticeProducer;
    @Resource
    private RedissonClient redissonClient;
    @Resource
    private UserBillService billService;
    @Resource
    private AppStoreProductService appStoreProductService;
    @Resource
    private PayServiceManager manager;

    @Resource
    private AsyncStoreOrderService asyncStoreOrderService;

    @Resource
    private WechatV3OrderRefundService wechatV3OrderRefundService;
    @Resource
    private PlatformTransactionManager transactionManager;
    @Resource
    private StoreOrderRefundLogMapper refundLogMapper;


    @Value("${yshop.demo}")
    private Boolean isDemo;


    @Override
    public Long createStoreOrder(StoreOrderCreateReqVO createReqVO) {
        // 插入
        StoreOrderDO storeOrder = StoreOrderConvert.INSTANCE.convert(createReqVO);
        storeOrderMapper.insert(storeOrder);
        // 返回
        return storeOrder.getId();
    }

    @Override
    public void updateStoreOrder(StoreOrderUpdateReqVO updateReqVO) {
        // 校验存在
        // 更新
        StoreOrderDO updateObj = StoreOrderConvert.INSTANCE.convert(updateReqVO);
        StoreOrderDO updateObj2 = storeOrderMapper.selectById(updateReqVO.getId());
        if (updateObj2 == null) {
            throw exception(STORE_ORDER_NOT_EXISTS);
        }
        if ((updateObj.getPaid() != null && !Objects.equals(updateObj.getPaid(), updateObj2.getPaid()))
                || (updateObj.getPayType() != null && !Objects.equals(updateObj.getPayType(), updateObj2.getPayType()))
                || (updateObj.getPayPrice() != null && (updateObj2.getPayPrice() == null
                || updateObj.getPayPrice().compareTo(updateObj2.getPayPrice()) != 0))
                || (updateObj.getPayTime() != null && !Objects.equals(updateObj.getPayTime(), updateObj2.getPayTime()))) {
            throw exception(ORDER_STATUS_ERROR);
        }
        // Payment facts are owned by the payment state machine. Matching request fields are
        // tolerated for legacy admin forms, but must not participate in this ordinary UPDATE.
        updateObj.setPaid(null);
        updateObj.setPayType(null);
        updateObj.setPayPrice(null);
        updateObj.setPayTime(null);

        //发货自取模式 直接收货
        if(UpdateOrderEnum.ORDER_SEND.getValue().equals(updateReqVO.getUpdateType())
                && updateObj.getOrderType().equals(OrderLogEnum.ORDER_TAKE_IN.getValue())){
           this.takeStoreOrder(updateObj.getId());
            //todo 异步打印小票 商业版本才有 官网购买：https://www.yixiang.co

           return;
        }
        //发货-外卖模式
        if(UpdateOrderEnum.ORDER_SEND.getValue().equals(updateReqVO.getUpdateType())
                && updateObj.getOrderType().equals(OrderLogEnum.ORDER_TAKE_OUT.getValue())){
            updateObj.setStatus(OrderInfoEnum.STATUS_1.getValue());
            //todo 异步打印小票 商业版本才有 官网购买：https://www.yixiang.co

        }
        //堂食模式
        if(UpdateOrderEnum.ORDER_SEND.getValue().equals(updateReqVO.getUpdateType())
                && updateObj.getOrderType().equals(OrderLogEnum.ORDER_TAKE_DESK.getValue())){

            //todo 异步打印小票 商业版本才有 官网购买：https://www.yixiang.co

        }
        storeOrderMapper.updateById(updateObj);

        if(UpdateOrderEnum.ORDER_SEND.getValue().equals(updateReqVO.getUpdateType())){
            //增加状态
            storeOrderStatusService.create(updateObj.getUid(),updateObj.getId(), OrderLogEnum.DELIVERY_GOODS.getValue(),
                    "已发货 快递公司：" + updateObj.getDeliveryName() + "快递单号：" + updateObj.getDeliveryId());

            MemberUserDO userInfo = userService.getUser(updateObj.getUid());
            //发送消息队列进行推送消息
//            if(userInfo.getLoginType().equals(AppFromEnum.ROUNTINE.getValue())){
//                weixinNoticeProducer.sendNoticeMessage(updateObj.getUid(), WechatTempateEnum.DELIVERY_SUCCESS.getValue(),
//                        WechatTempateEnum.SUBSCRIBE.getValue(),updateObj.getOrderId(),
//                        updateObj.getPayPrice().toString(),"",updateObj.getDeliveryName(),
//                        updateObj.getDeliveryId());
//            }else if(userInfo.getLoginType().equals(AppFromEnum.WECHAT.getValue())){
//                weixinNoticeProducer.sendNoticeMessage(updateObj.getUid(),WechatTempateEnum.PAY_SUCCESS.getValue(),
//                        WechatTempateEnum.TEMPLATES.getValue(),updateObj.getOrderId(),
//                        updateObj.getPayPrice().toString(),"",updateObj.getDeliveryName(),
//                        updateObj.getDeliveryId());
//            }

            //延时队列 1小时候自动收货
            try {
                RBlockingDeque<Object> blockingDeque = redissonClient.getBlockingDeque(ShopConstants.REDIS_ORDER_OUTTIME_UNCONFIRM);
                RDelayedQueue<Object> delayedQueue = redissonClient.getDelayedQueue(blockingDeque);
                delayedQueue.offer(OrderMsg.builder().orderId(updateObj.getOrderId()).build(), ShopConstants.ORDER_OUTTIME_UNCONFIRM, TimeUnit.MINUTES);
                String s = TimeUnit.SECONDS.toSeconds(ShopConstants.ORDER_OUTTIME_UNCONFIRM) + "分钟";
                log.info("添加延时队列成功 ，延迟时间：" + s);
            } catch (Exception e) {
                log.error(e.getMessage());
            }

        }

    }

    @Override
    public void deleteStoreOrder(Long id) {
        // 校验存在
        validateStoreOrderExists(id);
        // 删除
        StoreOrderDO storeOrderDO = StoreOrderDO.builder()
                .isSystemDel(ShopCommonEnum.DELETE_1.getValue())
                .id(id)
                .build();
        storeOrderMapper.updateById(storeOrderDO);
    }

    @Override
    public void payStoreOrder(Long id) {
        // 校验存在
        validateStoreOrderExists(id);
        StoreOrderDO storeOrderDO = storeOrderMapper.selectById(id);
        //下线支付
        appStoreOrderService.paySuccess(storeOrderDO.getOrderId(),PayTypeEnum.CASH.getValue());
    }

    @Override
    public void takeStoreOrder(Long id) {
        StoreOrderDO storeOrderDO = storeOrderMapper.selectById(id);
        appStoreOrderService.takeOrder(storeOrderDO.getOrderId(),storeOrderDO.getUid());
    }


    private void validateStoreOrderExists(Long id) {
        if (storeOrderMapper.selectById(id) == null) {
            throw exception(STORE_ORDER_NOT_EXISTS);
        }
    }

    @Override
    public StoreOrderRespVO getStoreOrder(Long id) {
        StoreOrderDO storeOrderDO = storeOrderMapper.selectById(id);
        StoreOrderRespVO storeOrderRespVO = StoreOrderConvert.INSTANCE.convert(storeOrderDO);
        MemberUserDO memberUserDO = memberUserMapper.selectById(storeOrderRespVO.getUid());
        UserRespVO  userRespVO = UserConvert.INSTANCE.convert4(memberUserDO);
        storeOrderRespVO.setUserRespVO(userRespVO);

        LambdaQueryWrapper<StoreOrderCartInfoDO> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(StoreOrderCartInfoDO::getOid,storeOrderDO.getId());
        List<StoreOrderCartInfoDO> storeOrderCartInfoDOList = storeOrderCartInfoMapper.selectList(wrapper);
        storeOrderRespVO.setStoreOrderCartInfoDOList(storeOrderCartInfoDOList);

        storeOrderRespVO.setStatusStr(this.handleOrderStatus(storeOrderRespVO.getPaid()
                ,storeOrderRespVO.getStatus(),storeOrderRespVO.getRefundStatus(),storeOrderRespVO.getIsSystemDel()));
        storeOrderRespVO.setStatusCode(StoreOrderStatusCode.codeOf(storeOrderRespVO.getPaid()
                ,storeOrderRespVO.getStatus(),storeOrderRespVO.getRefundStatus(),storeOrderRespVO.getIsSystemDel()).name());
        return storeOrderRespVO;
    }

    @Override
    public List<StoreOrderDO> getStoreOrderList(Collection<Long> ids) {
        return storeOrderMapper.selectBatchIds(ids);
    }

    /**
     * 订单查询
     * @param pageReqVO 分页查询
     * @return
     */
    @Override
    public PageResult<StoreOrderRespVO> getStoreOrderPage(StoreOrderPageReqVO pageReqVO) {
        PageResult<StoreOrderDO> pageResult =  storeOrderMapper.selectPage(pageReqVO);
        PageResult<StoreOrderRespVO> storeOrderRespVO =  StoreOrderConvert.INSTANCE.convertPage(pageResult);
        for (StoreOrderRespVO storeOrderRespVO1 : storeOrderRespVO.getList()) {
            LambdaQueryWrapper<StoreOrderCartInfoDO> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(StoreOrderCartInfoDO::getOid,storeOrderRespVO1.getId());
            List<StoreOrderCartInfoDO> storeOrderCartInfoDOList = storeOrderCartInfoMapper.selectList(wrapper);
            MemberUserDO memberUserDO = memberUserMapper.selectById(storeOrderRespVO1.getUid());
            UserRespVO  userRespVO = UserConvert.INSTANCE.convert4(memberUserDO);
            storeOrderRespVO1.setStoreOrderCartInfoDOList(storeOrderCartInfoDOList);
            storeOrderRespVO1.setUserRespVO(userRespVO);
            storeOrderRespVO1.setStatusStr(this.handleOrderStatus(storeOrderRespVO1.getPaid()
                    ,storeOrderRespVO1.getStatus(),storeOrderRespVO1.getRefundStatus(),storeOrderRespVO1.getIsSystemDel()));
            storeOrderRespVO1.setStatusCode(StoreOrderStatusCode.codeOf(storeOrderRespVO1.getPaid()
                    ,storeOrderRespVO1.getStatus(),storeOrderRespVO1.getRefundStatus(),storeOrderRespVO1.getIsSystemDel()).name());
        }
        return storeOrderRespVO;
    }

    @Override
    public List<StoreOrderDO> getStoreOrderList(StoreOrderExportReqVO exportReqVO) {
        return storeOrderMapper.selectList(exportReqVO);
    }

    /**
     * 确认订单退款
     *
     * @param id 单号
     * @param price   金额
     * @param type    ShopCommonEnum
     * @param salesId 售后id
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRED, rollbackFor = Exception.class)
    public void orderRefund(Long id, BigDecimal price, Integer type, Long salesId) {

        StoreOrderDO storeOrderDO = storeOrderMapper.selectById(id);
        if (storeOrderDO == null) {
            throw exception(STORE_ORDER_NOT_EXISTS);
        }
        if (wechatV3OrderRefundService.handles(storeOrderDO)) {
            wechatV3OrderRefundService.requestFullRefund(storeOrderDO.getOrderId(), price);
            return;
        }

        applyLegacyOrderRefund(storeOrderDO, price, type, salesId);
    }

    /**
     * Admin entry used after the controller's existing AdminShopScope check. V3 calls run without an
     * outer transaction so the durable freeze can commit before the network request; its coordinator
     * rechecks authorizedShopId while holding the order lock. Legacy refunds retain a locked transaction.
     */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED, rollbackFor = Exception.class)
    public void orderRefundScoped(Long id, BigDecimal price, Integer type, Long salesId, Long authorizedShopId) {
        StoreOrderDO snapshot = storeOrderMapper.selectById(id);
        if (snapshot == null) throw exception(STORE_ORDER_NOT_EXISTS);
        if (!Objects.equals(snapshot.getShopId(), authorizedShopId)) throw exception(FORBIDDEN);
        if (wechatV3OrderRefundService.handles(snapshot)) {
            wechatV3OrderRefundService.requestFullRefund(snapshot.getOrderId(), price, authorizedShopId);
            return;
        }
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            StoreOrderDO locked = storeOrderMapper.selectOne(new LambdaQueryWrapper<StoreOrderDO>()
                    .eq(StoreOrderDO::getId, id).last("FOR UPDATE"));
            if (locked == null) throw exception(STORE_ORDER_NOT_EXISTS);
            if (!Objects.equals(locked.getShopId(), authorizedShopId)) throw exception(FORBIDDEN);
            applyLegacyOrderRefund(locked, price, type, salesId);
        });
    }

    /** {@inheritDoc} */
    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED, rollbackFor = Exception.class)
    public void orderRefundPartialScoped(Long id, long refundAmountFen, String refundReason, String refundReasonRemark,
                                         Long operatorAdminId, String operatorName, Long authorizedShopId) {
        if (id == null || refundAmountFen <= 0) throw exception(ORDER_PRICE_ERROR);
        StoreOrderDO snapshot = storeOrderMapper.selectById(id);
        if (snapshot == null) throw exception(STORE_ORDER_NOT_EXISTS);
        if (!Objects.equals(snapshot.getShopId(), authorizedShopId)) throw exception(FORBIDDEN);
        if (wechatV3OrderRefundService.handles(snapshot)) {
            wechatV3OrderRefundService.requestRefund(snapshot.getOrderId(), refundAmountFen, refundReason,
                    refundReasonRemark, operatorAdminId, operatorName, authorizedShopId);
            return;
        }
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            StoreOrderDO locked = storeOrderMapper.selectOne(new LambdaQueryWrapper<StoreOrderDO>()
                    .eq(StoreOrderDO::getId, id).last("FOR UPDATE"));
            if (locked == null) throw exception(STORE_ORDER_NOT_EXISTS);
            if (!Objects.equals(locked.getShopId(), authorizedShopId)) throw exception(FORBIDDEN);
            applyLegacyPartialRefund(locked, refundAmountFen, refundReason, refundReasonRemark,
                    operatorAdminId, operatorName);
        });
    }

    /**
     * legacy 渠道（余额支付）的部分/全额退款：立即退回余额。
     * 优惠券/库存只在累计退完时回收（复用 completeRefundOrder 的 final 分支）；
     * 微信 V3 与水卡订单由 handles() 分流，不进入本方法。
     */
    private void applyLegacyPartialRefund(StoreOrderDO order, long refundFen, String reason, String remark,
                                          Long operatorAdminId, String operatorName) {
        if (!OrderInfoEnum.PAY_STATUS_1.getValue().equals(order.getPaid())
                || !Objects.equals(order.getIsSystemDel(), ShopCommonEnum.DELETE_0.getValue())
                || Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_1.getValue())
                || Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_2.getValue())) {
            throw exception(ORDER_STATUS_ERROR);
        }
        if (!PayTypeEnum.YUE.getValue().equals(order.getPayType())) throw exception(ORDER_STATUS_ERROR);
        long totalFen = exactOrderFen(order.getPayPrice());
        long alreadyFen = order.getRefundedFen() == null ? 0L : order.getRefundedFen();
        if (refundFen > totalFen - alreadyFen) throw exception(ORDER_PRICE_ERROR);
        boolean finalRefund = alreadyFen + refundFen >= totalFen;
        if (finalRefund && !appStoreOrderService.canRestoreCouponAndStock(order)) {
            throw exception(ORDER_STATUS_ERROR); // 优惠券/库存无法安全回收 → 不退钱，人工处理
        }

        userService.incMoney(order.getUid(), BigDecimal.valueOf(refundFen, 2));
        String outRefundNo = IdUtil.getSnowflake(0, 0).nextIdStr();
        order.setRefundStatus(OrderInfoEnum.REFUND_STATUS_1.getValue());
        if (storeOrderMapper.updateById(order) != 1) throw exception(ORDER_STATUS_ERROR);
        appStoreOrderService.completeRefundOrder(order.getOrderId(), refundFen, finalRefund);
        insertRefundAudit(order, outRefundNo, "YUE", refundFen, totalFen, reason, remark,
                operatorAdminId, operatorName, "SUCCEEDED", null,
                finalRefund ? "余额退款成功（累计退完）" : "余额部分退款成功");
    }

    private long exactOrderFen(BigDecimal amount) {
        try {
            if (amount == null || amount.signum() < 0) throw exception(ORDER_PRICE_ERROR);
            return amount.movePointRight(2).longValueExact();
        } catch (ArithmeticException invalid) {
            throw exception(ORDER_PRICE_ERROR);
        }
    }

    private void insertRefundAudit(StoreOrderDO order, String outRefundNo, String channel, long refundFen,
                                   long totalFen, String reason, String remark, Long operatorAdminId,
                                   String operatorName, String status, String wechatRefundId, String resultMsg) {
        StoreOrderRefundLogDO logRow = new StoreOrderRefundLogDO();
        logRow.setOrderId(order.getOrderId());
        logRow.setOrderPk(order.getId());
        logRow.setOutRefundNo(outRefundNo);
        logRow.setChannel(channel);
        logRow.setRefundAmountFen(refundFen);
        logRow.setAmountTotalFen(totalFen);
        logRow.setRefundReason(reason == null || reason.isBlank() ? "管理员退款" : reason);
        logRow.setRefundReasonRemark(remark);
        logRow.setOperatorAdminId(operatorAdminId);
        logRow.setOperatorName(operatorName);
        logRow.setStatus(status);
        logRow.setWechatRefundId(wechatRefundId);
        logRow.setResultMsg(resultMsg);
        if (refundLogMapper.insert(logRow) != 1) throw exception(ORDER_STATUS_ERROR);
    }

    private void applyLegacyOrderRefund(StoreOrderDO storeOrderDO, BigDecimal price, Integer type, Long salesId) {

        MemberUserDO userQueryVo = userService.getById(storeOrderDO.getUid());
        if (ObjectUtil.isNull(userQueryVo)) {
            throw exception(USER_NOT_EXISTS);
        }

        if (OrderInfoEnum.REFUND_STATUS_2.getValue().equals(storeOrderDO.getRefundStatus())) {
            throw exception(ORDER_REFUNDED);
        }

        if (storeOrderDO.getPayPrice().compareTo(price) < 0) {
            throw exception(ORDER_PRICE_ERROR);
        }

        storeOrderDO.setRefundStatus(OrderInfoEnum.REFUND_STATUS_2.getValue());
        storeOrderDO.setRefundPrice(price);


        //生成分布式唯一值用于退款订单
        String orderSn = IdUtil.getSnowflake(0, 0).nextIdStr();
        BigDecimal balance = userQueryVo.getNowMoney();
        //根据支付类型不同退款不同
        if (PayTypeEnum.YUE.getValue().equals(storeOrderDO.getPayType())) {
            //退款到余额
            userService.incMoney(storeOrderDO.getUid(), price);
            balance = balance.add(price);

        } else if (PayTypeEnum.WEIXIN.getValue().equals(storeOrderDO.getPayType())) {
            if(isDemo){
                throw exception(new ErrorCode(888888,"演示模式没有配置证书无法微信退款的哦！"));
            }
            log.error("{},{},{},{}",orderSn,storeOrderDO.getOrderId(),price,storeOrderDO.getPayPrice());
            RefundOrder refundOrder = new RefundOrder(orderSn,"",storeOrderDO.getOrderId(),price,storeOrderDO.getPayPrice());
            //查询微信退款
            if(StrUtil.isNotEmpty(storeOrderDO.getOutTradeNo())){
                RefundOrder refundQueryOrder = new RefundOrder();
                refundQueryOrder.setRefundNo(storeOrderDO.getOutTradeNo());
                Map<String, Object> objectMap =  manager.refundQuery(PayIdEnum.WX_MINIAPP.getValue(), refundQueryOrder);
                if(objectMap.get("'return_code'").toString().equals("SUCCESS")){
                    storeOrderMapper.updateById(storeOrderDO);
                    return;
                }
            }

            RefundResult refundResult = manager.refund(PayIdEnum.WX_MINIAPP.getValue(), refundOrder);
            if(refundResult.getCode().equals("FAIL")){
                log.error("支付退款错误：{}",refundResult.getMsg());
                throw exception(new ErrorCode(999999,refundResult.getMsg()));
            }else {
                if(refundResult.getResultCode().equals("FAIL")){
                    log.error("支付退款错误：{}",refundResult.getResultMsg());
                    throw exception(new ErrorCode(999998,refundResult.getResultMsg()));
                }
            }
            storeOrderDO.setOutTradeNo(orderSn);
        }else if (PayTypeEnum.ALI.getValue().equals(storeOrderDO.getPayType())){
            throw exception(new ErrorCode(999997,"支付宝暂时不支持退款"));
        }
        storeOrderMapper.updateById(storeOrderDO);
        //增加流水
        billService.income(storeOrderDO.getUid(), "商品退款", BillDetailEnum.CATEGORY_1.getValue(),
                BillDetailEnum.TYPE_5.getValue(),
                price.doubleValue(),
                balance.doubleValue(),
                "订单退款到余额" + price + "元", storeOrderDO.getId().toString(),orderSn);
        storeOrderStatusService.create(storeOrderDO.getUid(), storeOrderDO.getId(),
                OrderLogEnum.REFUND_ORDER_SUCCESS.getValue(), "退款给用户：" + price + "元");

        //退库存
        this.regressionStock(storeOrderDO,0);

    }

    /**
     * 订单30s内通知
     * @return
     */
    @Override
    public Long orderNotice() {
        LambdaQueryWrapper<StoreOrderDO> wrapper = new LambdaQueryWrapper();
        Long shopId = SecurityFrameworkUtils.getLoginUser().getShopId();
        if(shopId > 0) {
            wrapper.eq(StoreOrderDO::getShopId,shopId);
        }
        wrapper.eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue());
        LocalDateTime nowTime = LocalDateTime.now();
        wrapper.ge(StoreOrderDO::getCreateTime,nowTime.minusSeconds(30));

        return  storeOrderMapper.selectCount(wrapper);

    }

    /**
     * 退回库存
     *
     * @param order 订单
     */
    private void regressionStock(StoreOrderDO order, Integer type) {

        LambdaQueryWrapper<StoreOrderCartInfoDO> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(StoreOrderCartInfoDO::getOid, order.getId());

        List<StoreOrderCartInfoDO> cartInfoList = storeOrderCartInfoMapper.selectList(wrapper);
        for (StoreOrderCartInfoDO cartInfo : cartInfoList) {
            appStoreProductService.incProductStock(cartInfo.getNumber(), cartInfo.getProductId(), cartInfo.getSpec(),
                    0L, null);
        }
    }


    @Override
    public Map<String, Object> getShopOrderCount(Long shopId, LocalDate today) {
        LocalDateTime startOfDay = today.atStartOfDay();
        LocalDateTime startOfNextDay = today.plusDays(1).atStartOfDay();
        Map<String, Object> result = new LinkedHashMap<>();
        LambdaQueryWrapper<StoreOrderDO> base = new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getShopId, shopId);
        result.put("shopId", shopId);
        result.put("statDate", today.toString());
        // 账期口径日块（与德酒 daily_business 同构）：订单数按创建日，毛额=当日已付实付和，净额=毛额−当日订单退款成功额
        Map<String, Object> todayBlock = storeOrderDateMetrics(shopId, today);
        result.put("todayOrders", todayBlock.get("orders"));
        result.put("paidToday", todayBlock.get("paid"));
        result.put("validOrders", todayBlock.get("validOrders"));
        result.put("grossByOrderDateFen", todayBlock.get("grossByOrderDateFen"));
        result.put("refundTodayFen", todayBlock.get("refundFen"));
        result.put("netRevenueFen", todayBlock.get("netRevenueFen"));
        result.put("pendingFulfillment", storeOrderMapper.selectCount(base.clone()
                .eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())
                .eq(StoreOrderDO::getStatus, 0)
                .eq(StoreOrderDO::getRefundStatus, 0)));
        result.put("refunding", storeOrderMapper.selectCount(base.clone()
                .eq(StoreOrderDO::getRefundStatus, 1)));
        List<StoreOrderDO> paidTodayRows = storeOrderMapper.selectList(base.clone()
                .ge(StoreOrderDO::getPayTime, startOfDay)
                .lt(StoreOrderDO::getPayTime, startOfNextDay)
                .eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())
                .select(StoreOrderDO::getPayPrice));
        long revenueFen = paidTodayRows.stream()
                .map(StoreOrderDO::getPayPrice)
                .filter(Objects::nonNull)
                .mapToLong(price -> price.movePointRight(2).longValue())
                .sum();
        // 付款时间口径（历史字段，保持不变）：金额按付款时间汇总、未扣退款；净额看 netRevenueFen
        result.put("todayRevenueFen", revenueFen);
        Map<String, Object> yesterdayBlock = storeOrderDateMetrics(shopId, today.minusDays(1));
        result.put("yesterday", yesterdayBlock);
        result.put("comparison", buildComparison(todayBlock, yesterdayBlock));
        result.put("generatedAt", LocalDateTime.now(ZoneId.of("Asia/Shanghai"))
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        return result;
    }

    /**
     * 单日账期口径块：orders/paid/validOrders 按创建日计数（有效=已付且未整单退款 refundStatus!=2）；
     * grossByOrderDateFen=当日已付订单实付和；refundFen=当日创建订单的退款成功额（退款归属订单日，与德酒 refund_amount 同构）；
     * netRevenueFen=gross−refund（每单累计退款受退款预览上限约束，理论上不超过毛额，不做截断以暴露异常）。
     */
    private Map<String, Object> storeOrderDateMetrics(Long shopId, LocalDate date) {
        LocalDateTime startOfDay = date.atStartOfDay();
        LocalDateTime startOfNextDay = date.plusDays(1).atStartOfDay();
        LambdaQueryWrapper<StoreOrderDO> base = new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getShopId, shopId);
        Map<String, Object> block = new LinkedHashMap<>();
        block.put("orders", storeOrderMapper.selectCount(base.clone()
                .ge(StoreOrderDO::getCreateTime, startOfDay)
                .lt(StoreOrderDO::getCreateTime, startOfNextDay)));
        block.put("paid", storeOrderMapper.selectCount(base.clone()
                .ge(StoreOrderDO::getCreateTime, startOfDay)
                .lt(StoreOrderDO::getCreateTime, startOfNextDay)
                .eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())));
        block.put("validOrders", storeOrderMapper.selectCount(base.clone()
                .ge(StoreOrderDO::getCreateTime, startOfDay)
                .lt(StoreOrderDO::getCreateTime, startOfNextDay)
                .eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())
                .ne(StoreOrderDO::getRefundStatus, 2)));
        List<StoreOrderDO> paidRows = storeOrderMapper.selectList(base.clone()
                .ge(StoreOrderDO::getCreateTime, startOfDay)
                .lt(StoreOrderDO::getCreateTime, startOfNextDay)
                .eq(StoreOrderDO::getPaid, OrderInfoEnum.PAY_STATUS_1.getValue())
                .select(StoreOrderDO::getId, StoreOrderDO::getPayPrice));
        long grossFen = paidRows.stream()
                .map(StoreOrderDO::getPayPrice)
                .filter(Objects::nonNull)
                .mapToLong(price -> price.movePointRight(2).longValue())
                .sum();
        long refundFen = 0L;
        List<Long> orderPks = paidRows.stream()
                .map(StoreOrderDO::getId)
                .filter(Objects::nonNull)
                .toList();
        if (!orderPks.isEmpty()) {
            Long summed = refundLogMapper.selectSucceededFenByOrderPks(orderPks);
            refundFen = summed == null ? 0L : summed;
        }
        block.put("grossByOrderDateFen", grossFen);
        block.put("refundFen", refundFen);
        block.put("netRevenueFen", grossFen - refundFen);
        return block;
    }

    /** 环比（对昨日，百分比两位小数）；昨日基数为 0 时返回 null，由前端显示为占位符。 */
    private Map<String, Object> buildComparison(Map<String, Object> todayBlock, Map<String, Object> yesterdayBlock) {
        Map<String, Object> comparison = new LinkedHashMap<>();
        comparison.put("orders", percentChange(((Number) todayBlock.get("orders")).longValue(),
                ((Number) yesterdayBlock.get("orders")).longValue()));
        comparison.put("paid", percentChange(((Number) todayBlock.get("paid")).longValue(),
                ((Number) yesterdayBlock.get("paid")).longValue()));
        comparison.put("revenue", percentChange(((Number) todayBlock.get("netRevenueFen")).longValue(),
                ((Number) yesterdayBlock.get("netRevenueFen")).longValue()));
        return comparison;
    }

    private Double percentChange(long current, long base) {
        if (base == 0L) {
            return null;
        }
        return Math.round((current - base) * 10000.0 / base) / 100.0;
    }

    @Override
    public Map<String, Object> getShopStatusCount(Long shopId) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("shopId", shopId);
        // @TableLogic 自动过滤已删订单；分组用复合状态枚举（前后端同批维护），删除订单不计入分布
        List<StoreOrderDO> rows = storeOrderMapper.selectList(new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getShopId, shopId)
                .select(StoreOrderDO::getPaid, StoreOrderDO::getStatus, StoreOrderDO::getRefundStatus));
        Map<String, Long> counts = new LinkedHashMap<>();
        for (StoreOrderStatusCode code : StoreOrderStatusCode.values()) {
            counts.put(code.name(), 0L);
        }
        for (StoreOrderDO row : rows) {
            int del = Boolean.TRUE.equals(row.getDeleted()) ? 1 : 0;
            String key = StoreOrderStatusCode.codeOf(row.getPaid(), row.getStatus(), row.getRefundStatus(), del).name();
            counts.merge(key, 1L, Long::sum);
        }
        java.util.List<Map<String, Object>> rowsOut = new java.util.ArrayList<>();
        for (StoreOrderStatusCode code : StoreOrderStatusCode.values()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("key", code.name());
            item.put("label", code.label());
            item.put("orders", counts.getOrDefault(code.name(), 0L));
            rowsOut.add(item);
        }
        result.put("rows", rowsOut);
        result.put("total", (long) rows.size());
        Long pendingReview = refundLogMapper.selectSubmittedCountByShop(shopId);
        result.put("refundPendingReview", pendingReview == null ? 0L : pendingReview);
        return result;
    }

    @Override
    public Map<String, Object> getShopDailyTrend(Long shopId, LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw exception(BAD_REQUEST);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", from.toString());
        result.put("to", to.toString());
        LocalDateTime startOfDay = from.atStartOfDay();
        LocalDateTime startOfNextDay = to.plusDays(1).atStartOfDay();
        // 账期口径：按订单创建日分桶；退款经订单主键归属到创建日（与 getShopOrderCount 同构）
        List<StoreOrderDO> rows = storeOrderMapper.selectList(new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getShopId, shopId)
                .ge(StoreOrderDO::getCreateTime, startOfDay)
                .lt(StoreOrderDO::getCreateTime, startOfNextDay)
                .select(StoreOrderDO::getId, StoreOrderDO::getPayPrice,
                        StoreOrderDO::getPaid, StoreOrderDO::getRefundStatus, StoreOrderDO::getCreateTime));
        Map<LocalDate, Map<String, Object>> buckets = new LinkedHashMap<>();
        for (StoreOrderDO row : rows) {
            LocalDate day = row.getCreateTime() == null ? from : row.getCreateTime().toLocalDate();
            Map<String, Object> bucket = buckets.computeIfAbsent(day, k -> newDayBucket());
            bucket.put("orders", ((Number) bucket.get("orders")).longValue() + 1L);
            boolean paid = OrderInfoEnum.PAY_STATUS_1.getValue().equals(row.getPaid());
            if (!paid) {
                continue;
            }
            bucket.put("paid", ((Number) bucket.get("paid")).longValue() + 1L);
            if (row.getRefundStatus() == null || row.getRefundStatus() != 2) {
                bucket.put("validOrders", ((Number) bucket.get("validOrders")).longValue() + 1L);
            }
            if (row.getPayPrice() != null) {
                bucket.put("grossFen", ((Number) bucket.get("grossFen")).longValue()
                        + row.getPayPrice().movePointRight(2).longValue());
            }
        }
        List<Long> paidOrderPks = rows.stream()
                .filter(row -> OrderInfoEnum.PAY_STATUS_1.getValue().equals(row.getPaid()))
                .map(StoreOrderDO::getId)
                .filter(Objects::nonNull)
                .toList();
        Map<Long, Long> refundByOrder = new LinkedHashMap<>();
        if (!paidOrderPks.isEmpty()) {
            for (Map<String, Object> row : refundLogMapper.selectSucceededFenGroupedByOrder(paidOrderPks)) {
                Object pk = row.get("orderPk");
                Object fen = row.get("fen");
                if (pk instanceof Number && fen instanceof Number) {
                    refundByOrder.put(((Number) pk).longValue(), ((Number) fen).longValue());
                }
            }
        }
        for (StoreOrderDO row : rows) {
            if (!OrderInfoEnum.PAY_STATUS_1.getValue().equals(row.getPaid()) || row.getId() == null) {
                continue;
            }
            Long refundFen = refundByOrder.get(row.getId());
            if (refundFen == null) {
                continue;
            }
            LocalDate day = row.getCreateTime() == null ? from : row.getCreateTime().toLocalDate();
            Map<String, Object> bucket = buckets.computeIfAbsent(day, k -> newDayBucket());
            bucket.put("refundFen", ((Number) bucket.get("refundFen")).longValue() + refundFen);
        }
        java.util.List<Map<String, Object>> days = new java.util.ArrayList<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            Map<String, Object> bucket = buckets.get(day);
            if (bucket == null) {
                bucket = newDayBucket();
            }
            long grossFen = ((Number) bucket.get("grossFen")).longValue();
            long refundFen = ((Number) bucket.get("refundFen")).longValue();
            bucket.put("date", day.toString());
            bucket.put("netFen", grossFen - refundFen);
            days.add(bucket);
        }
        result.put("days", days);
        result.put("generatedAt", LocalDateTime.now(ZoneId.of("Asia/Shanghai"))
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        return result;
    }

    private Map<String, Object> newDayBucket() {
        Map<String, Object> bucket = new LinkedHashMap<>();
        bucket.put("orders", 0L);
        bucket.put("paid", 0L);
        bucket.put("validOrders", 0L);
        bucket.put("grossFen", 0L);
        bucket.put("refundFen", 0L);
        return bucket;
    }

    @Override
    public Map<String, Object> getShopProductRanking(Long shopId, LocalDate from, LocalDate to) {
        if (from == null || to == null || from.isAfter(to)) {
            throw exception(BAD_REQUEST);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", from.toString());
        result.put("to", to.toString());
        List<Map<String, Object>> rows = storeOrderRankingRows(shopId, from, to);
        result.put("period_by_quantity", topRows(rows, "quantity"));
        result.put("period_by_sales", topRows(rows, "salesFen"));
        result.put("generatedAt", LocalDateTime.now(ZoneId.of("Asia/Shanghai"))
                .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        return result;
    }

    /** 排行聚合行取数（已付订单 join 明细，金额换算分）；空结果直接返回空列表。 */
    private java.util.List<Map<String, Object>> storeOrderRankingRows(Long shopId, LocalDate from, LocalDate to) {
        List<Map<String, Object>> rows = storeOrderMapper.selectPaidProductRankingRows(shopId,
                from.atStartOfDay(), to.plusDays(1).atStartOfDay());
        return rows == null ? new java.util.ArrayList<>() : rows;
    }

    private java.util.List<Map<String, Object>> topRows(java.util.List<Map<String, Object>> rows, String metricKey) {
        java.util.Comparator<Map<String, Object>> byMetric = java.util.Comparator.comparingLong(
                row -> ((Number) row.get(metricKey)).longValue());
        return rows.stream()
                .sorted(byMetric.reversed())
                .limit(10)
                .map(row -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("productId", row.get("productId"));
                    item.put("title", row.get("title"));
                    item.put("quantity", row.get("quantity") instanceof Number ? ((Number) row.get("quantity")).longValue() : 0L);
                    item.put("orders", row.get("orders") instanceof Number ? ((Number) row.get("orders")).longValue() : 0L);
                    item.put("salesFen", row.get("salesFen") instanceof Number ? ((Number) row.get("salesFen")).longValue() : 0L);
                    return (Map<String, Object>) item;
                })
                .toList();
    }

    /**
     * 处理订单状态
     * @param payStatus
     * @param status
     * @param refundStatus
     * @param del
     * @return
     */
    private String handleOrderStatus(Integer payStatus,Integer status,Integer refundStatus,Integer del) {
        return StoreOrderStatusCode.labelOf(payStatus, status, refundStatus, del);
    }




}
