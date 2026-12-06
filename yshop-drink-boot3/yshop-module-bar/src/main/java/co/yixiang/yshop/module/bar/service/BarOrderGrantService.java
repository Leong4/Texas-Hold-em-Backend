package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.util.json.JsonUtils;
import co.yixiang.yshop.module.bar.dal.dataobject.*;
import co.yixiang.yshop.module.bar.dal.mysql.*;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.order.api.OrderRefundBenefitApi;
import co.yixiang.yshop.module.order.api.OrderDrinkCardPaymentApi;
import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.dao.DuplicateKeyException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.event.TransactionPhase;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

/** A frozen first-processing plan, atomic delivery and persistent, queryable outcomes. */
@Slf4j
@Service
@RequiredArgsConstructor
public class BarOrderGrantService implements OrderRefundBenefitApi {
    private final BarOrderQueryMapper orderQueryMapper;
    private final BarSkuGrantMapper skuGrantMapper;
    private final BarOrderGrantMapper grantMapper;
    private final BarAssetFlowMapper flowMapper;
    private final BarConfigMapper configMapper;
    private final BarOrderRefundReservationMapper refundReservations;
    private final BarAssetService assetService;
    private final BarShopService shops;
    private final PlatformTransactionManager transactionManager;
    private final List<OrderDrinkCardPaymentApi> cardPayments;

    public record GrantItem(long productId, String assetType, long itemId, long qty, String requestId) {}
    private record Plan(List<GrantItem> items, String status, String error) {}

    /** Successful payment transaction commits before the grant runs in its own transaction. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onPayNotice(PayNoticeMessage message) {
        if (message == null || message.getOrderId() == null) return;
        try { process(message.getOrderId(), true); }
        catch (Exception e) { log.error("[barOrderGrant][订单({}) 发放失败，请查询状态后重试]", message.getOrderId(), e); }
    }

    public boolean autoEnabled(Long shopId) {
        shops.requireShop(shopId);
        String value = configMapper.selectValue(autoKey(shopId));
        return value == null || Boolean.parseBoolean(value);
    }

    public void setAutoEnabled(Long shopId, boolean enabled) {
        tx().executeWithoutResult(status -> {
            shops.lockShop(shopId);
            if (configMapper.updateValue(autoKey(shopId), String.valueOf(enabled)) == 0)
                configMapper.insertValue(autoKey(shopId), String.valueOf(enabled));
        });
    }

    private String autoKey(Long shopId) { return "bar.order-grant.auto-enabled." + shopId; }

    public Long paidOrderShop(String orderId) {
        return ((Number) eligible(orderId, false).get("shop_id")).longValue();
    }

    public BarOrderGrantDO status(String orderId) {
        validateOrderId(orderId);
        return grantMapper.get(orderId);
    }

    /** Explicit retry uses the same frozen plan, even if automatic granting is disabled later. */
    public int onOrderPaid(String orderId) { return process(orderId, false); }

    private int process(String orderId, boolean automatic) {
        Map<String,Object> order = eligible(orderId, false);
        long shopId = ((Number) order.get("shop_id")).longValue();
        long userId = ((Number) order.get("uid")).longValue();
        // Freeze the first valid plan; preserve the original automatic policy even if plan creation fails.
        boolean[] autoAllowed = {true};
        // Commit the original switch before plan creation, so a failed/parallel attempt cannot recapture a newer switch.
        if (grantMapper.get(orderId) == null) {
            try {
                tx().executeWithoutResult(status -> {
                    eligible(orderId, true);
                    shops.lockShop(shopId);
                    if (grantMapper.get(orderId) != null) return;
                    BarOrderGrantDO origin = new BarOrderGrantDO();
                    origin.setOrderId(orderId); origin.setShopId(shopId); origin.setUserId(userId);
                    origin.setAutoAllowed(!automatic || autoEnabled(shopId)); origin.setStatus("PENDING");
                    grantMapper.insert(origin);
                });
            } catch (DuplicateKeyException concurrentCreate) {
                // Some engines may not serialize this row lock across the initial absent-row race.
                // The unique order key remains authoritative; continue only if the winner committed.
                if (grantMapper.get(orderId) == null) throw concurrentCreate;
            }
        }
        try {
            tx().executeWithoutResult(status -> {
                eligible(orderId, true);
                shops.lockShop(shopId); // lock upstream order; refund/deletion must not race the grant
                BarOrderGrantDO existing = grantMapper.get(orderId);
                autoAllowed[0] = existing != null ? Boolean.TRUE.equals(existing.getAutoAllowed())
                        : !automatic || autoEnabled(shopId);
                if (existing != null && (existing.getPlanJson() != null || (automatic && !autoAllowed[0] && "FAILED".equals(existing.getStatus())))) return;
                Plan plan = buildPlan(orderId, shopId, userId, automatic && !autoAllowed[0]);
                BarOrderGrantDO row = new BarOrderGrantDO();
                row.setOrderId(orderId); row.setShopId(shopId); row.setUserId(userId);
                row.setAutoAllowed(autoAllowed[0]);
                row.setPlanJson(JsonUtils.toJsonString(plan.items())); row.setStatus(plan.status());
                row.setLastError(plan.error());
                if (existing == null) grantMapper.insert(row); else grantMapper.freeze(row);
            });
        } catch (RuntimeException e) {
            saveFailure(orderId, shopId, userId, autoAllowed[0], e);
            throw e;
        }
        try {
            return Objects.requireNonNull(tx().execute(status -> {
                eligible(orderId, true);
                shops.lockShop(shopId);
                if (refundBlocksGrant(refundReservations.lock(orderId))) return 0;
                BarOrderGrantDO row = grantMapper.get(orderId);
                if (!Objects.equals(row.getShopId(), shopId) || !Objects.equals(row.getUserId(), userId))
                    throw exception(INVALID_ARGUMENT);
                if ("SUCCESS".equals(row.getStatus()) || (automatic && !Boolean.TRUE.equals(row.getAutoAllowed()))) return 0;
                if ("LEGACY_REVIEW".equals(row.getStatus())) throw exception(IDEMPOTENCY_CONFLICT);
                List<GrantItem> items = Arrays.asList(JsonUtils.parseObject(row.getPlanJson(), GrantItem[].class));
                int added = 0;
                for (GrantItem item : items) {
                    BarAssetType type = parseType(item.assetType());
                    assetService.validateGrant(shopId, type, item.itemId(), item.qty());
                    boolean existed = assetService.findByRequestId(shopId, userId, item.requestId()) != null;
                    assetService.changeOnce(shopId, userId, type, item.itemId(), item.qty(),
                            "ORDER", null, "订单联动发放", item.requestId());
                    if (!existed) added++;
                }
                grantMapper.outcome(orderId, "SUCCESS", null);
                return added;
            }));
        } catch (RuntimeException e) {
            // Failed asset transaction has ended; persist failure separately, without hiding the error.
            saveFailure(orderId, shopId, userId, autoAllowed[0], e);
            throw e;
        }
    }

    private void saveFailure(String orderId, long shopId, long userId, boolean autoAllowed, RuntimeException error) {
        String reason = "发放失败，请检查配置、券种和会员状态后重试";
        if (error instanceof co.yixiang.yshop.framework.common.exception.ServiceException business)
            reason += "；业务错误码=" + business.getCode();
        String message = reason;
        tx().executeWithoutResult(status -> {
            shops.lockShop(shopId);
            if (grantMapper.get(orderId) == null) {
                BarOrderGrantDO row = new BarOrderGrantDO();
                row.setOrderId(orderId); row.setShopId(shopId); row.setUserId(userId);
                row.setAutoAllowed(autoAllowed); row.setStatus("FAILED"); row.setLastError(message); grantMapper.insert(row);
            } else grantMapper.outcome(orderId, "FAILED", message);
        });
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public OrderRefundBenefitApi.Preparation prepareRefund(String orderId, String outRefundNo) {
        validateOrderId(orderId);
        if (outRefundNo == null || !outRefundNo.matches("[A-Za-z0-9_-]{1,32}")) throw exception(INVALID_ARGUMENT);
        Map<String,Object> order = orderQueryMapper.lockRefundPaidOrder(orderId);
        if (order == null || !(order.get("uid") instanceof Number)) throw exception(INVALID_ARGUMENT);
        BarOrderGrantDO grant = grantMapper.get(orderId);
        Long shopId = asLong(order.get("shop_id"));
        if (shopId == null && grant != null) shopId = grant.getShopId();
        // Non-bar orders have no bar-grant assets to reserve.
        if (shopId == null) return OrderRefundBenefitApi.Preparation.READY;
        long userId = ((Number) order.get("uid")).longValue();
        shops.lockShop(shopId);
        BarOrderRefundReservationDO reservation = refundReservations.lock(orderId);
        if (reservation != null) {
            if (Objects.equals(reservation.getOutRefundNo(), outRefundNo)
                    && "PREPARED".equals(reservation.getStatus())) return OrderRefundBenefitApi.Preparation.READY;
            if (refundBlocksGrant(reservation)) return OrderRefundBenefitApi.Preparation.MANUAL_REVIEW_REQUIRED;
        }

        boolean autoAllowed = grant == null ? autoEnabled(shopId) : Boolean.TRUE.equals(grant.getAutoAllowed());
        String originalStatus;
        List<GrantItem> items;
        if (grant == null || grant.getPlanJson() == null) {
            Plan plan;
            try {
                plan = buildPlan(orderId, shopId, userId, !autoAllowed);
            } catch (RuntimeException invalidPlan) {
                return saveManualReservation(orderId, outRefundNo, grant, "原始权益计划无法安全构建");
            }
            originalStatus = plan.status();
            items = plan.items();
            BarOrderGrantDO frozen = new BarOrderGrantDO();
            frozen.setOrderId(orderId); frozen.setShopId(shopId); frozen.setUserId(userId);
            frozen.setAutoAllowed(autoAllowed); frozen.setPlanJson(JsonUtils.toJsonString(items));
            frozen.setStatus(originalStatus); frozen.setLastError(plan.error());
            if (grant == null) grantMapper.insert(frozen); else grantMapper.freeze(frozen);
            grant = grant == null ? grantMapper.get(orderId) : frozen;
        } else {
            originalStatus = grant.getStatus();
            items = Arrays.asList(JsonUtils.parseObject(grant.getPlanJson(), GrantItem[].class));
        }

        if ("LEGACY_REVIEW".equals(originalStatus) || "REFUNDED".equals(originalStatus)) {
            return saveManualReservation(orderId, outRefundNo, grant, "原始权益快照不可安全逆向");
        }

        boolean assetsIssued = "SUCCESS".equals(originalStatus);
        if (assetsIssued) {
            try {
                Map<String,Long> required = new HashMap<>();
                for (GrantItem item : items) {
                    BarAssetType type = parseType(item.assetType());
                    assetService.validateGrant(shopId, type, item.itemId(), item.qty());
                    required.merge(type.name() + ":" + item.itemId(), item.qty(), Math::addExact);
                }
                for (Map.Entry<String,Long> need : required.entrySet()) {
                    String[] parts = need.getKey().split(":", 2);
                    if (assetService.getQty(shopId, userId, BarAssetType.valueOf(parts[0]), Long.parseLong(parts[1])) < need.getValue()) {
                        return saveManualReservation(orderId, outRefundNo, grant, "已发放权益不足以整单回收");
                    }
                }
            } catch (RuntimeException invalidPlan) {
                return saveManualReservation(orderId, outRefundNo, grant, "已发放权益配置无法安全回收");
            }
        }

        BarOrderRefundReservationDO next = reservation == null ? new BarOrderRefundReservationDO() : reservation;
        next.setOrderId(orderId); next.setOutRefundNo(outRefundNo); next.setStatus("PREPARED");
        next.setOriginalGrantStatus(originalStatus); next.setPlanJson(JsonUtils.toJsonString(items));
        next.setAssetsReserved(assetsIssued); next.setLastError(null);
        if (reservation == null) refundReservations.insert(next); else refundReservations.update(next);
        if (assetsIssued) {
            for (GrantItem item : items) {
                assetService.changeOnce(shopId, userId, parseType(item.assetType()), item.itemId(), -item.qty(),
                        "ORDER_REFUND", null, "订单退款预扣赠送权益", reserveKey(outRefundNo, item));
            }
        }
        return OrderRefundBenefitApi.Preparation.READY;
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public void markManualReview(String orderId, String outRefundNo, String reason) {
        validateOrderId(orderId);
        Map<String,Object> order = orderQueryMapper.lockRefundPaidOrder(orderId);
        if (order == null || !(order.get("uid") instanceof Number)) throw exception(INVALID_ARGUMENT);
        BarOrderGrantDO grant = grantMapper.get(orderId);
        Long shopId = asLong(order.get("shop_id"));
        if (shopId == null && grant != null) shopId = grant.getShopId();
        if (shopId == null) return;
        shops.lockShop(shopId);
        BarOrderRefundReservationDO row = refundReservations.lock(orderId);
        if (row != null && !Objects.equals(row.getOutRefundNo(), outRefundNo)) throw exception(IDEMPOTENCY_CONFLICT);
        if (row == null) row = new BarOrderRefundReservationDO();
        row.setOrderId(orderId); row.setOutRefundNo(outRefundNo); row.setStatus("MANUAL_REVIEW_REQUIRED");
        row.setOriginalGrantStatus(grant == null ? "PLAN_UNAVAILABLE" : grant.getStatus());
        row.setPlanJson(grant == null ? null : grant.getPlanJson());
        row.setAssetsReserved(false); row.setLastError(reason == null ? "退款逆向预检未通过" : reason);
        if (refundReservations.get(orderId) == null) refundReservations.insert(row); else refundReservations.update(row);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public void completeRefund(String orderId, String outRefundNo) {
        Map<String,Object> order = orderQueryMapper.lockRefundPaidOrder(orderId);
        if (order == null || !(order.get("uid") instanceof Number)) throw exception(INVALID_ARGUMENT);
        Long lockShopId = asLong(order.get("shop_id"));
        if (lockShopId == null) lockShopId = asLong(order.get("frozen_bar_shop_id"));
        if (lockShopId != null) shops.lockShop(lockShopId);
        BarOrderRefundReservationDO reservation = refundReservations.lock(orderId);
        if (reservation != null) {
            if (!Objects.equals(reservation.getOutRefundNo(), outRefundNo)) throw exception(IDEMPOTENCY_CONFLICT);
            if ("REFUNDED".equals(reservation.getStatus())) return;
            if (!"PREPARED".equals(reservation.getStatus())) throw exception(IDEMPOTENCY_CONFLICT);
            reservation.setStatus("REFUNDED");
            refundReservations.update(reservation);
        }
        if (!"DRINK_CARD".equals(order.get("pay_asset"))) return;
        Long mallShopId = asLong(order.get("mall_shop_id"));
        Long cardShopId = asLong(order.get("frozen_bar_shop_id"));
        long userId = ((Number) order.get("uid")).longValue();
        Long tenths = asLong(order.get("drink_card_tenths_payable"));
        if (mallShopId == null || cardShopId == null || tenths == null || tenths < 0) throw exception(INVALID_ARGUMENT);
        if (tenths == 0) return; // A free water-card order has no original card debit to return.
        if (cardPayments == null || cardPayments.size() != 1) throw exception(INVALID_ARGUMENT);
        cardPayments.get(0).refund(mallShopId, cardShopId, userId, tenths, orderId);
    }

    @Override
    @org.springframework.transaction.annotation.Transactional(rollbackFor = Exception.class)
    public void releaseRefund(String orderId, String outRefundNo) {
        Map<String,Object> order = orderQueryMapper.lockRefundPaidOrder(orderId);
        if (order == null || !(order.get("uid") instanceof Number)) throw exception(INVALID_ARGUMENT);
        Long lockShopId = asLong(order.get("shop_id"));
        if (lockShopId == null) lockShopId = asLong(order.get("frozen_bar_shop_id"));
        if (lockShopId != null) shops.lockShop(lockShopId);
        BarOrderRefundReservationDO reservation = refundReservations.lock(orderId);
        if (reservation == null) return;
        if (!Objects.equals(reservation.getOutRefundNo(), outRefundNo)) throw exception(IDEMPOTENCY_CONFLICT);
        if ("RELEASED".equals(reservation.getStatus())) return;
        if (!"PREPARED".equals(reservation.getStatus())) throw exception(IDEMPOTENCY_CONFLICT);
        if (Boolean.TRUE.equals(reservation.getAssetsReserved())) {
            BarOrderGrantDO grant = grantMapper.get(orderId);
            Long shopId = grant == null ? null : grant.getShopId();
            if (shopId == null) throw exception(INVALID_ARGUMENT);
            long userId = ((Number) order.get("uid")).longValue();
            shops.lockShop(shopId);
            List<GrantItem> items = Arrays.asList(JsonUtils.parseObject(reservation.getPlanJson(), GrantItem[].class));
            for (GrantItem item : items) {
                assetService.restoreOrderRefundAsset(shopId, userId, parseType(item.assetType()), item.itemId(), item.qty(),
                        releaseKey(outRefundNo, item));
            }
        }
        reservation.setStatus("RELEASED");
        reservation.setAssetsReserved(false);
        reservation.setLastError(null);
        refundReservations.update(reservation);
    }

    private OrderRefundBenefitApi.Preparation saveManualReservation(String orderId, String outRefundNo,
                                                                     BarOrderGrantDO grant, String reason) {
        BarOrderRefundReservationDO row = refundReservations.lock(orderId);
        if (row == null) row = new BarOrderRefundReservationDO();
        row.setOrderId(orderId); row.setOutRefundNo(outRefundNo); row.setStatus("MANUAL_REVIEW_REQUIRED");
        row.setOriginalGrantStatus(grant == null ? "PLAN_UNAVAILABLE" : grant.getStatus());
        row.setPlanJson(grant == null ? null : grant.getPlanJson());
        row.setAssetsReserved(false); row.setLastError(reason);
        if (refundReservations.get(orderId) == null) refundReservations.insert(row); else refundReservations.update(row);
        return OrderRefundBenefitApi.Preparation.MANUAL_REVIEW_REQUIRED;
    }

    private String reserveKey(String outRefundNo, GrantItem item) {
        String raw = "order-refund:" + outRefundNo + ":" + item.productId() + ":" + item.assetType() + ":" + item.itemId();
        try {
            return "ORDER_REFUND_V1:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8))).substring(0, 45);
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private String releaseKey(String outRefundNo, GrantItem item) {
        String raw = "order-refund-release:" + outRefundNo + ":" + item.productId() + ":" + item.assetType() + ":" + item.itemId();
        try {
            return "ORDER_REFUND_RELEASE_V1:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(StandardCharsets.UTF_8))).substring(0, 40);
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private boolean refundBlocksGrant(BarOrderRefundReservationDO reservation) {
        return reservation != null && List.of("PREPARED", "REFUNDED", "MANUAL_REVIEW_REQUIRED")
                .contains(reservation.getStatus());
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) return number.longValue();
        if (value instanceof String text) {
            try { return Long.parseLong(text); } catch (NumberFormatException ignored) { return null; }
        }
        return null;
    }

    private Plan buildPlan(String orderId, long shopId, long userId, boolean disabled) {
        // Historical flows have no original entitlement plan. Never infer missing benefits from today's SKU.
        List<BarAssetFlowDO> legacy = flowMapper.selectList(new LambdaQueryWrapper<BarAssetFlowDO>()
                .eq(BarAssetFlowDO::getShopId, shopId).eq(BarAssetFlowDO::getUserId, userId)
                .eq(BarAssetFlowDO::getBizType, "ORDER")
                .likeRight(BarAssetFlowDO::getRequestId, "order:" + orderId + ":"));
        if (legacy.stream().anyMatch(f -> f.getRequestId() != null && f.getRequestId().startsWith("order:" + orderId + ":")))
            return new Plan(List.of(), "LEGACY_REVIEW", "旧订单缺少原始权益快照，须核对历史流水，禁止按当前套餐补发");
        List<GrantItem> plan = new ArrayList<>();
        for (Map<String,Object> item : orderQueryMapper.orderItems(orderId)) {
            long productId = ((Number) item.get("product_id")).longValue();
            long num = ((Number) item.get("num")).longValue();
            if (num <= 0) throw exception(INVALID_ARGUMENT);
            if (orderQueryMapper.productExists(shopId, productId) != 1) throw exception(INVALID_ARGUMENT);
            List<BarSkuGrantDO> configs = skuGrantMapper.selectList(new LambdaQueryWrapper<BarSkuGrantDO>()
                    .eq(BarSkuGrantDO::getShopId, shopId).eq(BarSkuGrantDO::getProductId, productId)
                    .orderByAsc(BarSkuGrantDO::getId));
            for (BarSkuGrantDO config : configs) {
                long qty;
                try { qty = Math.multiplyExact(config.getQty(), num); }
                catch (ArithmeticException e) { throw exception(INVALID_ARGUMENT); }
                if (!disabled) assetService.validateGrant(shopId, parseType(config.getAssetType()), config.getItemId(), qty);
                plan.add(new GrantItem(productId, config.getAssetType(), config.getItemId(), qty,
                        requestKey(orderId, productId, config.getAssetType(), config.getItemId())));
            }
        }
        return new Plan(plan, disabled ? "DISABLED" : "PENDING", null);
    }

    private Map<String,Object> eligible(String orderId, boolean lock) {
        validateOrderId(orderId);
        Map<String,Object> order = lock ? orderQueryMapper.lockPaidOrder(orderId) : orderQueryMapper.findPaidOrder(orderId);
        if (order == null || !(order.get("shop_id") instanceof Number) || !(order.get("uid") instanceof Number))
            throw exception(INVALID_ARGUMENT);
        if ("DRINK_CARD".equals(order.get("pay_asset")) && (!(order.get("frozen_bar_shop_id") instanceof Number)
                || ((Number)order.get("frozen_bar_shop_id")).longValue() != ((Number)order.get("shop_id")).longValue()))
            throw exception(INVALID_ARGUMENT);
        BarOrderGrantDO origin = grantMapper.get(orderId);
        if (origin != null && (!java.util.Objects.equals(origin.getShopId(), ((Number)order.get("shop_id")).longValue())
                || !java.util.Objects.equals(origin.getUserId(), ((Number)order.get("uid")).longValue())))
            throw exception(INVALID_ARGUMENT);
        return order;
    }

    private void validateOrderId(String orderId) {
        if (orderId == null || !orderId.matches("[A-Za-z0-9_-]{1,32}")) throw exception(INVALID_ARGUMENT);
    }

    private BarAssetType parseType(String value) {
        try { return BarAssetType.valueOf(value); }
        catch (IllegalArgumentException | NullPointerException e) { throw exception(INVALID_ARGUMENT); }
    }

    private String requestKey(String orderId, long productId, String type, long itemId) {
        String key = "order:" + orderId + ":" + productId + ":" + type + ":" + itemId;
        if (key.length() <= 64) return key;
        try {
            return "order:" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(StandardCharsets.UTF_8))).substring(0, 58);
        } catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    private TransactionTemplate tx() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        return tx;
    }
}
