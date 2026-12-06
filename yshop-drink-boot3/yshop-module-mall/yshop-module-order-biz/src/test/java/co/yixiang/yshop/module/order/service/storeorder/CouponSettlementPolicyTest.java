package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.module.coupon.dal.dataobject.couponuser.CouponUserDO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.COUPON_NOT_CONDITION;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 券结算纯计算规则单测（L3 资金级）：全部整数分运算，覆盖半价取整、范围命中、封顶与组合场景。
 *
 * @author yshop
 */
class CouponSettlementPolicyTest {

    private static CouponUserDO discountCoupon(Integer percent, Integer maxDiscountFen,
                                               Integer scopeType, List<Long> scopeProductIds) {
        CouponUserDO coupon = new CouponUserDO();
        coupon.setDiscountType(CouponSettlementPolicy.DISCOUNT_TYPE_DISCOUNT);
        coupon.setDiscountPercent(percent);
        coupon.setMaxDiscountFen(maxDiscountFen);
        coupon.setScopeType(scopeType);
        coupon.setScopeProductIds(scopeProductIds);
        return coupon;
    }

    @Test
    void halfPriceWholeOrderFloorsDiscountAtCent() {
        // 105.01 元 → 10501 分 × 50% = 5250.5 → 向下取整 5250 分 = 52.50 元
        CouponUserDO coupon = discountCoupon(50, 0,
                CouponSettlementPolicy.SCOPE_WHOLE_ORDER, null);
        long discount = CouponSettlementPolicy.computeDiscountFen(coupon,
                new BigDecimal("105.01"), List.of(new CouponSettlementPolicy.CouponLine(1L, 10501L)));
        assertEquals(5250L, discount);
        assertEquals(0, new BigDecimal("52.50").compareTo(BigDecimal.valueOf(discount, 2)));
    }

    @Test
    void halfPriceWholeOrderOddAmountFloorsDown() {
        // 33.33 元 → 3333 分 × 50% = 1666.5 → 向下取整 1666 分 = 16.66 元
        CouponUserDO coupon = discountCoupon(50, 0,
                CouponSettlementPolicy.SCOPE_WHOLE_ORDER, null);
        long discount = CouponSettlementPolicy.computeDiscountFen(coupon,
                new BigDecimal("33.33"), List.of(new CouponSettlementPolicy.CouponLine(1L, 3333L)));
        assertEquals(1666L, discount);
    }

    @Test
    void legacyReceiptWithoutScopeTypeBehavesAsWholeOrder() {
        // 迁移前旧券：scopeType=NULL 按整单处理。
        CouponUserDO coupon = discountCoupon(50, 0, null, null);
        assertTrue(CouponSettlementPolicy.isScopeApplicable(coupon,
                List.of(new CouponSettlementPolicy.CouponLine(3L, 1000L))));
    }

    @Test
    void specifiedScopeAppliesOnlyToMatchedLines() {
        // 命中行(商品2,5000分)参与，未命中行(商品3,3000分)不参与：5000−floor(5000×50/100)=2500
        CouponUserDO coupon = discountCoupon(50, 0,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of(2L, 7L));
        List<CouponSettlementPolicy.CouponLine> lines = List.of(
                new CouponSettlementPolicy.CouponLine(2L, 5000L),
                new CouponSettlementPolicy.CouponLine(3L, 3000L));
        assertTrue(CouponSettlementPolicy.isScopeApplicable(coupon, lines));
        assertEquals(2500L, CouponSettlementPolicy.computeDiscountFen(coupon,
                new BigDecimal("80.00"), lines));
    }

    @Test
    void specifiedScopeWithoutMatchedLineIsNotApplicable() {
        CouponUserDO coupon = discountCoupon(50, 0,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of(2L, 7L));
        assertFalse(CouponSettlementPolicy.isScopeApplicable(coupon,
                List.of(new CouponSettlementPolicy.CouponLine(3L, 5000L))));
        // 范围配置缺失（空数组）视为不可用，fail-closed。
        CouponUserDO emptyScope = discountCoupon(50, 0,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of());
        assertFalse(CouponSettlementPolicy.isScopeApplicable(emptyScope,
                List.of(new CouponSettlementPolicy.CouponLine(3L, 5000L))));
        CouponUserDO nullScope = discountCoupon(50, 0,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, null);
        assertFalse(CouponSettlementPolicy.isScopeApplicable(nullScope,
                List.of(new CouponSettlementPolicy.CouponLine(3L, 5000L))));
    }

    @Test
    void activeCapTruncatesDiscount() {
        CouponUserDO coupon = discountCoupon(50, 1000,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of(2L));
        long discount = CouponSettlementPolicy.computeDiscountFen(coupon, new BigDecimal("100.00"),
                List.of(new CouponSettlementPolicy.CouponLine(2L, 10000L)));
        // 10000−5000=5000 > 封顶1000 → 取1000
        assertEquals(1000L, discount);
    }

    @Test
    void zeroOrMissingCapMeansNoCap() {
        List<CouponSettlementPolicy.CouponLine> lines = List.of(
                new CouponSettlementPolicy.CouponLine(2L, 10000L));
        CouponUserDO zeroCap = discountCoupon(50, 0,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of(2L));
        assertEquals(5000L, CouponSettlementPolicy.computeDiscountFen(zeroCap, new BigDecimal("100.00"), lines));
        CouponUserDO nullCap = discountCoupon(50, null,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of(2L));
        assertEquals(5000L, CouponSettlementPolicy.computeDiscountFen(nullCap, new BigDecimal("100.00"), lines));
    }

    @Test
    void capEqualToDiscountKeepsDiscountUnchanged() {
        CouponUserDO coupon = discountCoupon(50, 5000,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of(2L));
        long discount = CouponSettlementPolicy.computeDiscountFen(coupon, new BigDecimal("100.00"),
                List.of(new CouponSettlementPolicy.CouponLine(2L, 10000L)));
        // 优惠=5000 恰等于封顶 → 不截断
        assertEquals(5000L, discount);
    }

    @Test
    void discountScopeAndCapComboAcrossMultipleLines() {
        // 商品1命中(9999分,30%折),商品2未命中(1000分)：9999−floor(9999×30/100)=7000 > 封顶5000 → 5000
        CouponUserDO coupon = discountCoupon(30, 5000,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of(1L));
        List<CouponSettlementPolicy.CouponLine> lines = List.of(
                new CouponSettlementPolicy.CouponLine(1L, 9999L),
                new CouponSettlementPolicy.CouponLine(2L, 1000L));
        assertEquals(5000L, CouponSettlementPolicy.computeDiscountFen(coupon,
                new BigDecimal("109.99"), lines));
        // 不封顶时=7000分=70.00元
        CouponUserDO uncapped = discountCoupon(30, 0,
                CouponSettlementPolicy.SCOPE_SPECIFIED_PRODUCT, List.of(1L));
        assertEquals(7000L, CouponSettlementPolicy.computeDiscountFen(uncapped,
                new BigDecimal("109.99"), lines));
    }

    @Test
    void invalidPercentFailsClosedAsCouponNotCondition() {
        for (Integer percent : new Integer[]{null, 0, 100, -1, 101}) {
            CouponUserDO coupon = discountCoupon(percent, 0,
                    CouponSettlementPolicy.SCOPE_WHOLE_ORDER, null);
            ServiceException ex = assertThrows(ServiceException.class, () ->
                    CouponSettlementPolicy.computeDiscountFen(coupon, new BigDecimal("100.00"),
                            List.of(new CouponSettlementPolicy.CouponLine(1L, 10000L))));
            assertEquals(COUPON_NOT_CONDITION.getCode(), ex.getCode());
        }
    }

    @Test
    void legacyReductionReceiptIsNotDiscountCoupon() {
        CouponUserDO legacy = new CouponUserDO();
        assertFalse(CouponSettlementPolicy.isDiscountCoupon(legacy));
        CouponUserDO reduction = new CouponUserDO();
        reduction.setDiscountType(CouponSettlementPolicy.DISCOUNT_TYPE_REDUCTION);
        assertFalse(CouponSettlementPolicy.isDiscountCoupon(reduction));
        CouponUserDO discount = new CouponUserDO();
        discount.setDiscountType(CouponSettlementPolicy.DISCOUNT_TYPE_DISCOUNT);
        assertTrue(CouponSettlementPolicy.isDiscountCoupon(discount));
    }

    @Test
    void toFenUsesDownRoundingWithoutFloatingPoint() {
        assertEquals(200L, CouponSettlementPolicy.toFen(new BigDecimal("2.00")));
        assertEquals(0L, CouponSettlementPolicy.toFen(BigDecimal.ZERO));
        assertEquals(0L, CouponSettlementPolicy.toFen(null));
        // 超过2位的小数向下取整到分
        assertEquals(1055L, CouponSettlementPolicy.toFen(new BigDecimal("10.555")));
    }

}
