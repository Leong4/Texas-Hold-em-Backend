package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.module.coupon.dal.dataobject.couponuser.CouponUserDO;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.COUPON_NOT_CONDITION;

/**
 * 券结算纯计算规则（满减/折扣共用），全部整数分运算，禁止浮点。
 *
 * 优惠公式（设计稿 2026-11-10 §二）：
 * 指定商品范围：优惠=Σ(行原价−行原价×percent/100 向下取整)，仅命中行参与；
 * 整单范围：优惠=总额×(1−percent/100) 向下取整；
 * 封顶：优惠额 > max_discount_fen（>0 时）取封顶值。
 *
 * 兼容口径：discountType/scopeType 为 NULL（迁移前旧券）按满减+整单处理。
 *
 * @author yshop
 */
public final class CouponSettlementPolicy {

    /** 优惠方式:0=满减(现有行为),1=折扣。 */
    public static final int DISCOUNT_TYPE_REDUCTION = 0;
    public static final int DISCOUNT_TYPE_DISCOUNT = 1;
    /** 适用范围:0=整单(不指定商品),1=指定商品。 */
    public static final int SCOPE_WHOLE_ORDER = 0;
    public static final int SCOPE_SPECIFIED_PRODUCT = 1;
    /** 指定商品范围最多可选商品数。 */
    public static final int MAX_SCOPE_PRODUCT_IDS = 50;

    /** 结算行：商品id + 行原价（分）。 */
    public record CouponLine(long productId, long linePriceFen) {
    }

    private CouponSettlementPolicy() {}

    /** 是否折扣券；NULL（旧券）按满减处理。 */
    public static boolean isDiscountCoupon(CouponUserDO coupon) {
        return coupon != null && Integer.valueOf(DISCOUNT_TYPE_DISCOUNT).equals(coupon.getDiscountType());
    }

    /** 订单商品行是否命中券的适用范围；NULL（旧券）按整单处理。 */
    public static boolean isScopeApplicable(CouponUserDO coupon, List<CouponLine> lines) {
        if (coupon == null) return false;
        if (!Integer.valueOf(SCOPE_SPECIFIED_PRODUCT).equals(coupon.getScopeType())) return true;
        List<Long> scopeProductIds = coupon.getScopeProductIds();
        if (scopeProductIds == null || scopeProductIds.isEmpty() || lines == null || lines.isEmpty()) {
            return false;
        }
        return lines.stream().anyMatch(line -> line != null
                && scopeProductIds.contains(line.productId()));
    }

    /**
     * 金额转整数分（向下取整）；调用方保证金额非负。
     */
    public static long toFen(BigDecimal amount) {
        if (amount == null) return 0L;
        return amount.movePointRight(2).setScale(0, RoundingMode.DOWN).longValueExact();
    }

    /**
     * 折扣券优惠额（分）。入参非法（折扣率缺失或越界）抛 COUPON_NOT_CONDITION，与现有口径一致。
     */
    public static long computeDiscountFen(CouponUserDO coupon, BigDecimal sumPrice, List<CouponLine> lines) {
        Integer percent = coupon.getDiscountPercent();
        if (percent == null || percent < 1 || percent > 99) throw exception(COUPON_NOT_CONDITION);
        long discountFen;
        if (Integer.valueOf(SCOPE_SPECIFIED_PRODUCT).equals(coupon.getScopeType())) {
            // 指定商品范围：仅命中行参与，优惠=Σ(行原价−行原价×percent/100 向下取整)。
            List<Long> scopeProductIds = coupon.getScopeProductIds();
            if (scopeProductIds == null || scopeProductIds.isEmpty()) throw exception(COUPON_NOT_CONDITION);
            discountFen = 0L;
            if (lines != null) {
                for (CouponLine line : lines) {
                    if (line == null || !scopeProductIds.contains(line.productId())) continue;
                    discountFen = Math.addExact(discountFen,
                            Math.subtractExact(line.linePriceFen(),
                                    Math.multiplyExact(line.linePriceFen(), percent) / 100));
                }
            }
        } else {
            // 整单范围：优惠=总额×(1−percent/100) 向下取整。
            long totalFen = toFen(sumPrice);
            discountFen = Math.multiplyExact(totalFen, 100 - percent) / 100;
        }
        discountFen = capDiscountFen(coupon, discountFen);
        return Math.min(discountFen, toFen(sumPrice));
    }

    /**
     * 封顶：优惠额 > max_discount_fen（>0 时）取封顶值；0=不封顶。
     */
    public static long capDiscountFen(CouponUserDO coupon, long discountFen) {
        Integer maxDiscountFen = coupon.getMaxDiscountFen();
        if (maxDiscountFen == null || maxDiscountFen <= 0) return discountFen;
        return Math.min(discountFen, maxDiscountFen.longValue());
    }

}
