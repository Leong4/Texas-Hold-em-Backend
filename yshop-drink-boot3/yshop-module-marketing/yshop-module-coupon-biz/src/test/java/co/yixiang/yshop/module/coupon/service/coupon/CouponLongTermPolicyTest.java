package co.yixiang.yshop.module.coupon.service.coupon;

import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 内测 #007/#009 规则单测：长期有效（endTime=null）、发行数量 0=不限量、发行/投放期窗口。
 */
class CouponLongTermPolicyTest {

    private static CouponDO coupon() {
        var coupon = new CouponDO();
        coupon.setType(0);
        coupon.setIsSwitch(1);
        coupon.setLimit(0);
        coupon.setTitle("长期券");
        coupon.setLeast(new BigDecimal("0"));
        coupon.setValue(new BigDecimal("0"));
        coupon.setReceive(0);
        coupon.setDistribute(0);
        return coupon;
    }

    @Test void longTermValidityIsSupportedAndActive() {
        var now = LocalDateTime.of(2026, 11, 13, 12, 0);
        var coupon = coupon();
        coupon.setStartTime(now.minusDays(1));
        coupon.setEndTime(null); // 长期有效
        assertTrue(CouponReceivePolicy.isSupportedTemplate(coupon));
        assertTrue(CouponReceivePolicy.isActiveAt(coupon, now));
    }

    @Test void longTermValidityStillRequiresStartTime() {
        var coupon = coupon();
        coupon.setStartTime(null);
        coupon.setEndTime(null);
        assertFalse(CouponReceivePolicy.isSupportedTemplate(coupon));
        assertFalse(CouponReceivePolicy.isActiveAt(coupon, LocalDateTime.now()));
    }

    @Test void zeroDistributeMeansUnlimitedInventory() {
        var coupon = coupon();
        coupon.setStartTime(LocalDateTime.now().minusMinutes(1));
        coupon.setEndTime(null);
        coupon.setReceive(999);
        coupon.setDistribute(0); // 不限量
        assertTrue(CouponReceivePolicy.hasInventory(coupon));
        coupon.setDistribute(999);
        assertFalse(CouponReceivePolicy.hasInventory(coupon)); // 非零时仍受库存约束
    }

    @Test void grantWindowGatesReceiving() {
        var now = LocalDateTime.of(2026, 11, 13, 12, 0);
        var coupon = coupon();
        coupon.setStartTime(now.minusDays(1));
        coupon.setEndTime(null);
        coupon.setGrantStartTime(now.plusHours(1)); // 投放期未开始
        coupon.setGrantEndTime(null);
        assertFalse(CouponReceivePolicy.isActiveAt(coupon, now));
        coupon.setGrantStartTime(now.minusHours(2));
        coupon.setGrantEndTime(now.minusHours(1)); // 投放期已结束
        assertFalse(CouponReceivePolicy.isActiveAt(coupon, now));
        coupon.setGrantEndTime(now.plusHours(1)); // 投放期进行中
        assertTrue(CouponReceivePolicy.isActiveAt(coupon, now));
    }

    @Test void discountTemplateAllowsZeroLeastAndValueAfterNormalize() {
        var coupon = coupon();
        coupon.setStartTime(LocalDateTime.now().minusMinutes(1));
        coupon.setEndTime(null);
        // 服务层已把折扣券留空的 least/value 归一化为 0；策略层只拦负数金额
        coupon.setLeast(new BigDecimal("0"));
        coupon.setValue(new BigDecimal("0"));
        assertTrue(CouponReceivePolicy.isSupportedTemplate(coupon));
        coupon.setLeast(new BigDecimal("-1"));
        assertFalse(CouponReceivePolicy.isSupportedTemplate(coupon));
    }
}
