package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.enums.OrderInfoEnum;
import co.yixiang.yshop.module.order.api.OrderRefundBenefitApi;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderRefundLogDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.WechatV3PaymentDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.WechatV3RefundDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderRefundLogMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderPaymentMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderRefundMapper;
import co.yixiang.yshop.module.pay.v3.api.WechatRefundFact;
import co.yixiang.yshop.module.pay.v3.api.WechatRefundQuery;
import co.yixiang.yshop.module.pay.v3.api.WechatRefundRequest;
import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import co.yixiang.yshop.module.order.api.OrderRefundBenefitApi.Preparation;
import co.yixiang.yshop.module.pay.v3.api.WechatMerchantIdentity;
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
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.ORDER_PRICE_ERROR;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.ORDER_REFUNDED;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.ORDER_STATUS_ERROR;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.PARAM_ERROR;
import static co.yixiang.yshop.module.order.enums.ErrorCodeConstants.STORE_ORDER_NOT_EXISTS;

/** Persistent full refunds. Gateway calls are always outside the transaction that freezes the refund. */
@Slf4j
@Service
public class WechatV3OrderRefundService {
    private final WechatV3Gateway gateway;
    private final StoreOrderMapper orders;
    private final WechatV3OrderPaymentMapper payments;
    private final WechatV3OrderRefundMapper refunds;
    private final StoreOrderRefundLogMapper refundLogs;
    private final AppStoreOrderService orderService;
    private final OrderRefundBenefitApi benefits;
    private final PlatformTransactionManager transactionManager;
    private final long queryDelayMs;

    public WechatV3OrderRefundService(WechatV3Gateway gateway, StoreOrderMapper orders,
                                    WechatV3OrderPaymentMapper payments, WechatV3OrderRefundMapper refunds,
                                    StoreOrderRefundLogMapper refundLogs,
                                    AppStoreOrderService orderService, OrderRefundBenefitApi benefits,
                                    PlatformTransactionManager transactionManager,
                                    @Value("${yshop.pay.wechat-v3.query-interval-ms:30000}") long queryDelayMs) {
        this.gateway = gateway;
        this.orders = orders;
        this.payments = payments;
        this.refunds = refunds;
        this.refundLogs = refundLogs;
        this.orderService = orderService;
        this.benefits = benefits;
        this.transactionManager = transactionManager;
        this.queryDelayMs = Math.max(1000L, queryDelayMs);
    }

    /** Route all water-card returns and persisted V3 orders around the legacy immediate-refund path. */
    public boolean handles(StoreOrderDO order) {
        if (order == null) return false;
        if ("DRINK_CARD".equals(order.getPayAsset())) return true;
        if (isV3Marked(order)) return true;
        return gateway.isEnabled() && order.getOrderId() != null && payments.getByOrder(order.getOrderId()) != null;
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void requestFullRefund(String orderId, BigDecimal requestedAmount) {
        requestFullRefundInternal(orderId, requestedAmount, null, false);
    }

    /** Scope-aware admin entry; the expected shop is checked again under the refund freeze lock. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void requestFullRefund(String orderId, BigDecimal requestedAmount, Long authorizedShopId) {
        requestFullRefundInternal(orderId, requestedAmount, authorizedShopId, true);
    }

    /** Partial-refund admin entry: amount in fen, audited reason, operator identity. */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void requestRefund(String orderId, long refundFen, String refundReason, String refundReasonRemark,
                              Long operatorAdminId, String operatorName, Long authorizedShopId) {
        if (blank(refundReason)) throw exception(PARAM_ERROR);
        requestRefundInternal(orderId, refundFen, refundReason, refundReasonRemark,
                operatorAdminId, operatorName, authorizedShopId, true);
    }

    /** Refundable remainder in fen (order paid total minus every refund that still occupies quota). */
    public long refundableFen(String orderId) {
        StoreOrderDO order = orders.selectOne(new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getOrderId, orderId));
        if (order == null) throw exception(STORE_ORDER_NOT_EXISTS);
        long totalFen = exactFen(order.getPayPrice());
        return Math.max(0L, totalFen - refunds.sumActiveFenByOrder(orderId));
    }

    private void requestFullRefundInternal(String orderId, BigDecimal requestedAmount,
                                           Long authorizedShopId, boolean enforceShopScope) {
        if (blank(orderId) || requestedAmount == null || requestedAmount.signum() < 0) throw exception(PARAM_ERROR);
        requestRefundInternal(orderId, exactFen(requestedAmount), "整单退款", null,
                null, null, authorizedShopId, enforceShopScope);
    }

    private void requestRefundInternal(String orderId, long requestedFen, String refundReason, String refundReasonRemark,
                                       Long operatorAdminId, String operatorName,
                                       Long authorizedShopId, boolean enforceShopScope) {
        if (blank(orderId) || requestedFen < 0) throw exception(PARAM_ERROR);
        StoreOrderDO snapshot = orders.selectOne(new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getOrderId, orderId));
        if (snapshot == null) throw exception(STORE_ORDER_NOT_EXISTS);
        if (enforceShopScope && !Objects.equals(snapshot.getShopId(), authorizedShopId)) throw exception(ORDER_STATUS_ERROR);
        if ("DRINK_CARD".equals(snapshot.getPayAsset())) {
            requestDrinkCardRefund(orderId, requestedFen, refundReason, refundReasonRemark,
                    operatorAdminId, operatorName, authorizedShopId, enforceShopScope);
            return;
        }
        if (!gateway.isEnabled()) throw exception(ORDER_STATUS_ERROR);

        Attempt attempt = transactionTemplate().execute(status ->
                freezeRefund(orderId, requestedFen, refundReason, refundReasonRemark,
                        operatorAdminId, operatorName, authorizedShopId, enforceShopScope));
        if (attempt == null) throw exception(ORDER_STATUS_ERROR);
        if (attempt.manualReview()) throw exception(ORDER_STATUS_ERROR);
        if (attempt.existingPending()) return; // Repeated admin requests never create a second refund number.
        if (attempt.payment() == null || attempt.refund() == null) throw exception(ORDER_STATUS_ERROR);

        WechatRefundFact fact;
        try {
            WechatV3PaymentDO payment = attempt.payment();
            WechatV3RefundDO refund = attempt.refund();
            fact = gateway.refund(new WechatRefundRequest(payment.getAppId(), payment.getMchId(),
                    payment.getOutTradeNo(), refund.getOutRefundNo(), refund.getRefundAmountFen(),
                    refund.getAmountTotalFen(), refund.getCurrency(), refundReason));
        } catch (RuntimeException uncertain) {
            scheduleRetry(attempt.refund().getId(), "UNKNOWN", errorCode(uncertain));
            log.warn("Wechat V3 order refund deferred; category={}", errorCode(uncertain));
            throw exception(ORDER_STATUS_ERROR);
        }
        ApplyResult result;
        try {
            result = transactionTemplate().execute(status -> applyRefundFactInTransaction(fact));
        } catch (RuntimeException failure) {
            // The remote fact may already be terminal. Keep the same out_refund_no and retry its query.
            scheduleRetry(attempt.refund().getId(), "UNKNOWN", errorCode(failure));
            throw exception(ORDER_STATUS_ERROR);
        }
        if (result == ApplyResult.FAILED || result == ApplyResult.MANUAL_REVIEW) throw exception(ORDER_STATUS_ERROR);
    }

    private Attempt freezeRefund(String orderId, long requestedFen, String refundReason, String refundReasonRemark,
                                 Long operatorAdminId, String operatorName,
                                 Long authorizedShopId, boolean enforceShopScope) {
        StoreOrderDO order = lockOrder(orderId);
        if (order == null) throw exception(STORE_ORDER_NOT_EXISTS);
        if (enforceShopScope && !Objects.equals(order.getShopId(), authorizedShopId)) throw exception(ORDER_STATUS_ERROR);
        if (!isV3Marked(order) || !OrderInfoEnum.PAY_STATUS_1.getValue().equals(order.getPaid())
                || !Objects.equals(order.getIsSystemDel(), 0)) throw exception(ORDER_STATUS_ERROR);
        if (requestedFen <= 0) throw exception(ORDER_PRICE_ERROR);
        long totalFen = exactFen(order.getPayPrice());
        if (totalFen <= 0) throw exception(ORDER_PRICE_ERROR);

        WechatV3PaymentDO payment = payments.lockByOrder(orderId);
        if (payment == null || !"PAID".equals(payment.getStatus()) || blank(payment.getTransactionId())
                || payment.getAmountFen() == null || payment.getAmountFen() != totalFen
                || !"CNY".equals(payment.getCurrency()) || !isV3MarkedFor(order, payment)) {
            throw exception(ORDER_STATUS_ERROR);
        }
        if (Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_2.getValue())) throw exception(ORDER_REFUNDED);
        // 已占用额度 = 已成功 + 在途 + 人工复核未决；本次退款不得超出可退余额。
        long occupiedFen = refunds.sumActiveFenByOrder(orderId);
        long refundableFen = totalFen - occupiedFen;
        if (requestedFen > refundableFen) throw exception(ORDER_PRICE_ERROR);
        WechatV3RefundDO latest = refunds.lockLatestByOrder(orderId);
        if (latest != null && isPending(latest.getStatus())) return new Attempt(payment, latest, false, true);
        if (latest != null && "MANUAL_REVIEW_REQUIRED".equals(latest.getStatus())) throw exception(ORDER_STATUS_ERROR);

        WechatMerchantIdentity identity = gateway.merchantIdentity();
        if (identity == null || !Objects.equals(payment.getAppId(), identity.appId())
                || !Objects.equals(payment.getMchId(), identity.mchId())) throw exception(ORDER_STATUS_ERROR);
        String outRefundNo = UUID.randomUUID().toString().replace("-", "");
        // 优惠券/积分/库存只在累计退完（本次退到可退余额为 0）时回收；部分退款绝不提前回收。
        boolean finalRefund = requestedFen == refundableFen;
        boolean reclaimable = orderService.prepareRefundFreeze(orderId, requestedFen, finalRefund);
        if (!reclaimable) {
            benefits.markManualReview(orderId, outRefundNo, "订单优惠券或库存无法安全回收");
            WechatV3RefundDO manual = newRefund(order, payment, outRefundNo, requestedFen, totalFen, "MANUAL_REVIEW_REQUIRED");
            manual.setLastErrorCode("ORDER_REVERSAL_PREFLIGHT");
            if (refunds.insert(manual) != 1) throw exception(ORDER_STATUS_ERROR);
            insertRefundLog(order, outRefundNo, requestedFen, totalFen, refundReason, refundReasonRemark,
                    operatorAdminId, operatorName, "MANUAL_REVIEW_REQUIRED", null, "订单优惠券或库存无法安全回收");
            return new Attempt(payment, manual, true, false);
        }
        if (finalRefund && benefits.prepareRefund(orderId, outRefundNo) != Preparation.READY) {
            WechatV3RefundDO manual = newRefund(order, payment, outRefundNo, requestedFen, totalFen, "MANUAL_REVIEW_REQUIRED");
            manual.setLastErrorCode("BAR_ASSET_RECLAIM_BLOCKED");
            if (refunds.insert(manual) != 1) throw exception(ORDER_STATUS_ERROR);
            insertRefundLog(order, outRefundNo, requestedFen, totalFen, refundReason, refundReasonRemark,
                    operatorAdminId, operatorName, "MANUAL_REVIEW_REQUIRED", null, "酒馆资产回收被阻断");
            return new Attempt(payment, manual, true, false);
        }
        WechatV3RefundDO refund = newRefund(order, payment, outRefundNo, requestedFen, totalFen, "PREPARED");
        if (refunds.insert(refund) != 1) throw exception(ORDER_STATUS_ERROR);
        insertRefundLog(order, outRefundNo, requestedFen, totalFen, refundReason, refundReasonRemark,
                operatorAdminId, operatorName, "SUBMITTED", null, finalRefund ? "本次退款退完全部可退余额" : "部分退款");
        return new Attempt(payment, refund, false, false);
    }

    private void requestDrinkCardRefund(String orderId, long amountFen, String refundReason, String refundReasonRemark,
                                        Long operatorAdminId, String operatorName,
                                        Long authorizedShopId, boolean enforceShopScope) {
        Boolean completed = transactionTemplate().execute(status -> {
            StoreOrderDO order = lockOrder(orderId);
            if (order == null || !"DRINK_CARD".equals(order.getPayAsset())
                    || !"drink_card".equals(order.getPayType())
                    || enforceShopScope && !Objects.equals(order.getShopId(), authorizedShopId)
                    || !OrderInfoEnum.PAY_STATUS_1.getValue().equals(order.getPaid())
                    || !Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_0.getValue())
                    && !Objects.equals(order.getRefundStatus(), OrderInfoEnum.REFUND_STATUS_1.getValue())) {
                throw exception(ORDER_STATUS_ERROR);
            }
            long totalFen = exactFen(order.getPayPrice());
            if (amountFen != totalFen || totalFen != 0 || order.getDrinkCardTenthsPayable() == null
                    || order.getDrinkCardTenthsPayable() < 0) throw exception(ORDER_PRICE_ERROR);
            String outRefundNo = UUID.randomUUID().toString().replace("-", "");
            if (!orderService.prepareRefundFreeze(orderId, 0L, true)) {
                benefits.markManualReview(orderId, outRefundNo, "订单优惠券或库存无法安全回收");
                insertRefundLog(order, outRefundNo, 0L, 0L, refundReason, refundReasonRemark,
                        operatorAdminId, operatorName, "MANUAL_REVIEW_REQUIRED", null, "订单优惠券或库存无法安全回收");
                return false;
            }
            if (benefits.prepareRefund(orderId, outRefundNo) != Preparation.READY) {
                insertRefundLog(order, outRefundNo, 0L, 0L, refundReason, refundReasonRemark,
                        operatorAdminId, operatorName, "MANUAL_REVIEW_REQUIRED", null, "酒馆资产回收被阻断");
                return false;
            }
            benefits.completeRefund(orderId, outRefundNo); // Returns the exact frozen original card debit.
            orderService.completeRefundOrder(orderId, 0L, true);
            insertRefundLog(order, outRefundNo, 0L, 0L, refundReason, refundReasonRemark,
                    operatorAdminId, operatorName, "SUCCEEDED", null, "水卡支付整单退回");
            return true;
        });
        if (!Boolean.TRUE.equals(completed)) throw exception(ORDER_STATUS_ERROR);
    }

    private void insertRefundLog(StoreOrderDO order, String outRefundNo, long refundFen, long totalFen,
                                 String refundReason, String refundReasonRemark,
                                 Long operatorAdminId, String operatorName, String status,
                                 String wechatRefundId, String resultMsg) {
        StoreOrderRefundLogDO logRow = new StoreOrderRefundLogDO();
        logRow.setOrderId(order.getOrderId());
        logRow.setOrderPk(order.getId());
        logRow.setOutRefundNo(outRefundNo);
        logRow.setChannel("WECHAT_V3");
        logRow.setRefundAmountFen(refundFen);
        logRow.setAmountTotalFen(totalFen);
        logRow.setRefundReason(refundReason == null || refundReason.isBlank() ? "管理员退款" : refundReason);
        logRow.setRefundReasonRemark(refundReasonRemark);
        logRow.setOperatorAdminId(operatorAdminId);
        logRow.setOperatorName(operatorName);
        logRow.setStatus(status);
        logRow.setWechatRefundId(wechatRefundId);
        logRow.setResultMsg(resultMsg);
        if (refundLogs.insert(logRow) != 1) throw exception(ORDER_STATUS_ERROR);
    }

    @Transactional(rollbackFor = Exception.class)
    public void applyRefundFact(WechatRefundFact fact) {
        applyRefundFactInTransaction(fact);
    }

    @Scheduled(fixedDelayString = "${yshop.pay.wechat-v3.query-interval-ms:30000}")
    public void queryDueRefunds() {
        if (!gateway.isEnabled()) return;
        for (WechatV3RefundDO refund : refunds.selectDue(LocalDateTime.now(), 50)) {
            try {
                WechatRefundFact fact = gateway.queryRefund(new WechatRefundQuery(
                        refund.getAppId(), refund.getMchId(), refund.getOutRefundNo()));
                transactionTemplate().execute(status -> applyRefundFactInTransaction(fact));
            } catch (RuntimeException failure) {
                scheduleRetry(refund.getId(), "UNKNOWN", errorCode(failure));
                log.warn("Wechat V3 refund query deferred; category={}", errorCode(failure));
            }
        }
    }

    private ApplyResult applyRefundFactInTransaction(WechatRefundFact fact) {
        if (fact == null || blank(fact.outRefundNo())) throw exception(PARAM_ERROR);
        WechatV3RefundDO first = refunds.getByOutRefundNo(fact.outRefundNo());
        if (first == null) throw exception(STORE_ORDER_NOT_EXISTS);
        StoreOrderDO order = lockOrder(first.getOrderId());
        if (order == null) throw exception(STORE_ORDER_NOT_EXISTS);
        WechatV3PaymentDO payment = payments.lockByOrder(first.getOrderId());
        WechatV3RefundDO refund = refunds.lockByOutRefundNo(fact.outRefundNo());
        if (payment == null || refund == null || !Objects.equals(refund.getOrderId(), order.getOrderId())) {
            throw exception(ORDER_STATUS_ERROR);
        }
        validateRefundFact(payment, refund, fact);

        if ("SUCCEEDED".equals(refund.getStatus())) {
            if (!"SUCCESS".equals(fact.refundStatus()) || !Objects.equals(refund.getRefundId(), fact.refundId()))
                throw exception(ORDER_STATUS_ERROR);
            return ApplyResult.DUPLICATE;
        }
        if ("FAILED".equals(refund.getStatus())) {
            if ("CLOSED".equals(fact.refundStatus())) return ApplyResult.DUPLICATE;
            throw exception(ORDER_STATUS_ERROR);
        }
        if ("MANUAL_REVIEW_REQUIRED".equals(refund.getStatus())
                && !("ABNORMAL".equals(refund.getLastErrorCode()) && "SUCCESS".equals(fact.refundStatus()))) {
            throw exception(ORDER_STATUS_ERROR);
        }
        if (!isPending(refund.getStatus()) && !"MANUAL_REVIEW_REQUIRED".equals(refund.getStatus())) {
            throw exception(ORDER_STATUS_ERROR);
        }

        if ("SUCCESS".equals(fact.refundStatus())) {
            if (fact.successTime() == null) throw exception(ORDER_STATUS_ERROR);
            if (!OrderInfoEnum.REFUND_STATUS_1.getValue().equals(order.getRefundStatus())) throw exception(ORDER_STATUS_ERROR);
            // 优惠券/积分/库存只在累计退完时回收；部分退款只记账与标记。
            long alreadyFen = order.getRefundedFen() == null ? 0L : order.getRefundedFen();
            long totalFen = payment.getAmountFen() == null ? 0L : payment.getAmountFen();
            boolean finalRefund = alreadyFen + refund.getRefundAmountFen() >= totalFen;
            if (finalRefund) {
                benefits.completeRefund(order.getOrderId(), refund.getOutRefundNo());
            }
            orderService.completeRefundOrder(order.getOrderId(), refund.getRefundAmountFen(), finalRefund);
            refund.setStatus("SUCCEEDED");
            refund.setRefundId(fact.refundId());
            refund.setSuccessTime(fact.successTime().atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime());
            refund.setNextQueryAt(null);
            refund.setLastErrorCode(null);
            if (refunds.updateFact(refund) != 1) throw exception(ORDER_STATUS_ERROR);
            refundLogs.finishByOutRefundNo(refund.getOutRefundNo(), "SUCCEEDED", fact.refundId(),
                    finalRefund ? "退款成功（累计退完）" : "部分退款成功");
            return ApplyResult.SUCCEEDED;
        }
        if ("CLOSED".equals(fact.refundStatus())) {
            benefits.releaseRefund(order.getOrderId(), refund.getOutRefundNo());
            orderService.releaseRefundOrder(order.getOrderId());
            refund.setStatus("FAILED");
            refund.setRefundId(fact.refundId());
            refund.setNextQueryAt(null);
            refund.setLastErrorCode("CLOSED");
            if (refunds.updateFact(refund) != 1) throw exception(ORDER_STATUS_ERROR);
            refundLogs.finishByOutRefundNo(refund.getOutRefundNo(), "FAILED", fact.refundId(), "微信侧关闭退款");
            return ApplyResult.FAILED;
        }
        if ("PROCESSING".equals(fact.refundStatus())) {
            refund.setStatus("PROCESSING");
            refund.setRefundId(fact.refundId());
            refund.setNextQueryAt(LocalDateTime.now().plusNanos(queryDelayMs * 1_000_000L));
            refund.setLastErrorCode(null);
            if (refunds.updateFact(refund) != 1) throw exception(ORDER_STATUS_ERROR);
            return ApplyResult.PENDING;
        }
        if ("ABNORMAL".equals(fact.refundStatus())) {
            refund.setStatus("MANUAL_REVIEW_REQUIRED");
            refund.setRefundId(fact.refundId());
            refund.setNextQueryAt(null);
            refund.setLastErrorCode("ABNORMAL");
            if (refunds.updateFact(refund) != 1) throw exception(ORDER_STATUS_ERROR);
            return ApplyResult.MANUAL_REVIEW;
        }
        throw exception(ORDER_STATUS_ERROR);
    }

    private void validateRefundFact(WechatV3PaymentDO payment, WechatV3RefundDO refund, WechatRefundFact fact) {
        if (!Objects.equals(payment.getOrderId(), refund.getOrderId())
                || !Objects.equals(payment.getOutTradeNo(), fact.outTradeNo())
                || !Objects.equals(refund.getOutRefundNo(), fact.outRefundNo())
                || !Objects.equals(payment.getTransactionId(), fact.transactionId())
                || !Objects.equals(refund.getTransactionId(), fact.transactionId())
                || !Objects.equals(payment.getAppId(), fact.appId())
                || !Objects.equals(refund.getAppId(), fact.appId())
                || !Objects.equals(payment.getMchId(), fact.mchId())
                || !Objects.equals(refund.getMchId(), fact.mchId())
                || !Objects.equals(refund.getRefundAmountFen(), fact.refundAmountFen())
                || !Objects.equals(refund.getAmountTotalFen(), fact.amountTotalFen())
                || !"CNY".equals(payment.getCurrency()) || !"CNY".equals(refund.getCurrency())
                || !"CNY".equals(fact.currency()) || blank(fact.refundId())
                || (refund.getRefundId() != null && !Objects.equals(refund.getRefundId(), fact.refundId()))
                || !List.of("SUCCESS", "CLOSED", "PROCESSING", "ABNORMAL").contains(fact.refundStatus())) {
            throw exception(ORDER_STATUS_ERROR);
        }
    }

    private WechatV3RefundDO newRefund(StoreOrderDO order, WechatV3PaymentDO payment,
                                       String outRefundNo, long refundFen, long totalFen, String status) {
        WechatV3RefundDO refund = new WechatV3RefundDO();
        refund.setOrderId(order.getOrderId());
        refund.setOutRefundNo(outRefundNo);
        refund.setAppId(payment.getAppId());
        refund.setMchId(payment.getMchId());
        refund.setTransactionId(payment.getTransactionId());
        refund.setRefundAmountFen(refundFen);
        refund.setAmountTotalFen(totalFen);
        refund.setCurrency("CNY");
        refund.setStatus(status);
        refund.setNextQueryAt(LocalDateTime.now().plusNanos(queryDelayMs * 1_000_000L));
        return refund;
    }

    private void scheduleRetry(Long refundId, String status, String category) {
        transactionTemplate().executeWithoutResult(tx -> refunds.markUnknown(refundId, status,
                LocalDateTime.now().plusNanos(queryDelayMs * 1_000_000L), safeCode(category)));
    }

    private boolean isPending(String status) {
        return List.of("PREPARED", "REQUESTED", "PROCESSING", "UNKNOWN").contains(status);
    }

    private StoreOrderDO lockOrder(String orderId) {
        return orders.selectOne(new LambdaQueryWrapper<StoreOrderDO>()
                .eq(StoreOrderDO::getOrderId, orderId).last("FOR UPDATE"));
    }

    private TransactionTemplate transactionTemplate() {
        TransactionTemplate template = new TransactionTemplate(transactionManager);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    private long exactFen(BigDecimal amount) {
        try {
            if (amount == null || amount.signum() < 0) throw exception(ORDER_PRICE_ERROR);
            return amount.movePointRight(2).longValueExact();
        } catch (ArithmeticException invalid) {
            throw exception(ORDER_PRICE_ERROR);
        }
    }

    private boolean isV3Marked(StoreOrderDO order) {
        return order.getOutTradeNo() != null && order.getOutTradeNo().startsWith("WV3:");
    }

    private boolean isV3MarkedFor(StoreOrderDO order, WechatV3PaymentDO payment) {
        return Objects.equals(order.getOutTradeNo(), "WV3:" + payment.getOutTradeNo());
    }

    private String errorCode(RuntimeException failure) {
        return failure == null ? "unknown" : failure.getClass().getSimpleName();
    }

    private String safeCode(String value) {
        if (value == null || value.isBlank()) return "unknown";
        return value.length() <= 64 ? value.replaceAll("[^A-Za-z0-9_.-]", "_") : "gateway_error";
    }

    private boolean blank(String value) { return value == null || value.isBlank(); }

    private enum ApplyResult { DUPLICATE, PENDING, SUCCEEDED, FAILED, MANUAL_REVIEW }
    private record Attempt(WechatV3PaymentDO payment, WechatV3RefundDO refund,
                           boolean manualReview, boolean existingPending) { }
}
