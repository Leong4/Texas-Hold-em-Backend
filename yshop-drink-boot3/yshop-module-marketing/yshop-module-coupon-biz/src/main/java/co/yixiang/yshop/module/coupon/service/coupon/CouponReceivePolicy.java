package co.yixiang.yshop.module.coupon.service.coupon;

import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** Shared eligibility rules for new app receipts and staff issues. */
public final class CouponReceivePolicy {

    private CouponReceivePolicy() {}

    /** Null is a legacy unconfigured-free value; retain it without normalizing the stored data. */
    public static boolean isFreeScore(Integer score) {
        return score == null || score == 0;
    }

    /** Legacy type=2 templates remain readable but cannot be newly issued. */
    public static boolean isSupportedTemplate(CouponDO coupon) {
        return coupon != null
                && (Integer.valueOf(0).equals(coupon.getType()) || Integer.valueOf(1).equals(coupon.getType()))
                && isFreeScore(coupon.getScore())
                && coupon.getLimit() != null && coupon.getLimit() >= 0
                && coupon.getTitle() != null && !coupon.getTitle().isBlank()
                && nonNegative(coupon.getLeast()) && nonNegative(coupon.getValue())
                // 内测 #007：endTime=null 表示券有效期长期有效，仍要求开始时间存在且结束时间（如有）晚于开始。
                && coupon.getStartTime() != null
                && (coupon.getEndTime() == null || coupon.getEndTime().isAfter(coupon.getStartTime()));
    }

    public static boolean isActiveAt(CouponDO coupon, LocalDateTime now) {
        if (coupon == null || !Integer.valueOf(1).equals(coupon.getIsSwitch()) || now == null
                || coupon.getStartTime() == null) {
            return false;
        }
        // 起始边界保持旧口径：严格晚于开始时间。
        if (!now.isAfter(coupon.getStartTime())) {
            return false;
        }
        // 内测 #007：券有效期止为 null = 长期有效；非空时严格早于结束时间。
        if (coupon.getEndTime() != null && !now.isBefore(coupon.getEndTime())) {
            return false;
        }
        // 内测 #007：发行/投放期（null=不限）框定可领取窗口。
        if (coupon.getGrantStartTime() != null && now.isBefore(coupon.getGrantStartTime())) {
            return false;
        }
        return coupon.getGrantEndTime() == null || !now.isAfter(coupon.getGrantEndTime());
    }

    public static boolean hasInventory(CouponDO coupon) {
        if (coupon == null || coupon.getReceive() == null || coupon.getReceive() < 0
                || coupon.getDistribute() == null) {
            return false;
        }
        // 内测 #007 已确认：发行数量 0 = 不限量。
        if (coupon.getDistribute() == 0) {
            return true;
        }
        return coupon.getDistribute() > 0 && coupon.getReceive() < coupon.getDistribute();
    }

    private static boolean nonNegative(BigDecimal value) {
        return value != null && value.signum() >= 0;
    }
}
