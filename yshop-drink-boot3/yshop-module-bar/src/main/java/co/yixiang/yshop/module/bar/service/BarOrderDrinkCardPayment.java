package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.mysql.BarShopMapper;
import co.yixiang.yshop.module.order.api.OrderDrinkCardPaymentApi;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;

/** Bridges order payments to the bar's atomic and idempotent asset ledger. */
@Service
@RequiredArgsConstructor
public class BarOrderDrinkCardPayment implements OrderDrinkCardPaymentApi {

    private static final long MAX_ORDER_DRINK_CARD_TENTHS = 99_999_999L;

    private final BarShopMapper barShopMapper;
    private final BarAssetService assetService;
    private final BarShopService shopService;

    @Override
    @Transactional(rollbackFor = Exception.class)
    public Long resolveBarShopId(Long mallShopId, Long userId) {
        requirePositive(mallShopId);
        requirePositive(userId);
        shopService.requireMember(userId);
        Long initiallyResolved = resolveUniqueActiveBarShopId(mallShopId);
        lockActiveShop(initiallyResolved);
        Long lockedResolution = resolveUniqueActiveBarShopId(mallShopId);
        if (!Objects.equals(initiallyResolved, lockedResolution)) throw exception(INVALID_ARGUMENT);
        return lockedResolution;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long consume(Long mallShopId, Long frozenBarShopId, Long userId,
                        long positiveTenths, String orderId) {
        requirePositive(mallShopId);
        requirePositive(frozenBarShopId);
        requirePositive(userId);
        if (positiveTenths <= 0 || positiveTenths > MAX_ORDER_DRINK_CARD_TENTHS
                || orderId == null || orderId.isBlank()) {
            throw exception(INVALID_ARGUMENT);
        }
        // Lock the frozen bar row first; mapping changes on this shop use the same row lock.
        lockActiveShop(frozenBarShopId);
        Long currentBarShopId = resolveUniqueActiveBarShopId(mallShopId);
        if (!Objects.equals(currentBarShopId, frozenBarShopId)) {
            throw exception(INVALID_ARGUMENT);
        }
        return assetService.consumeDrinkCardOnce(frozenBarShopId, userId, positiveTenths, orderId);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public long refund(Long mallShopId, Long frozenBarShopId, Long userId,
                       long positiveTenths, String orderId) {
        requirePositive(mallShopId);
        requirePositive(frozenBarShopId);
        requirePositive(userId);
        if (positiveTenths <= 0 || positiveTenths > MAX_ORDER_DRINK_CARD_TENTHS
                || orderId == null || orderId.isBlank()) throw exception(INVALID_ARGUMENT);
        lockActiveShop(frozenBarShopId);
        Long currentBarShopId = resolveUniqueActiveBarShopId(mallShopId);
        if (!Objects.equals(currentBarShopId, frozenBarShopId)) throw exception(INVALID_ARGUMENT);
        return assetService.refundDrinkCardOnce(frozenBarShopId, userId, positiveTenths, orderId);
    }

    private Long resolveUniqueActiveBarShopId(Long mallShopId) {
        List<Map<String, Object>> activeShops = barShopMapper.activeList();
        if (activeShops == null) throw exception(INVALID_ARGUMENT);
        Long match = null;
        for (Map<String, Object> row : activeShops) {
            if (row == null || !Objects.equals(asLong(row.get("mallShopId")), mallShopId)) continue;
            Long barShopId = asLong(row.get("id"));
            if (barShopId == null || barShopId <= 0 || match != null) {
                throw exception(INVALID_ARGUMENT);
            }
            match = barShopId;
        }
        if (match == null) throw exception(INVALID_ARGUMENT);
        return match;
    }

    private void lockActiveShop(Long barShopId) {
        if (barShopMapper.lockActive(barShopId) == null) throw exception(INVALID_ARGUMENT);
    }

    private Long asLong(Object value) {
        if (value instanceof Number number) return number.longValue();
        if (value instanceof String text) {
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private void requirePositive(Long value) {
        if (value == null || value <= 0) throw exception(INVALID_ARGUMENT);
    }
}
