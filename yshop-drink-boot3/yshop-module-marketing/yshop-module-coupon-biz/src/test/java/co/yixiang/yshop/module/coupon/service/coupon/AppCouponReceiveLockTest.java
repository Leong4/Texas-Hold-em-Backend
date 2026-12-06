package co.yixiang.yshop.module.coupon.service.coupon;

import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;
import co.yixiang.yshop.module.coupon.dal.dataobject.couponuser.CouponUserDO;
import co.yixiang.yshop.module.coupon.dal.mysql.coupon.CouponMapper;
import co.yixiang.yshop.module.coupon.dal.mysql.couponuser.CouponUserMapper;
import co.yixiang.yshop.module.coupon.service.couponuser.AppCouponUserService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AppCouponReceiveLockTest {
    @Test void appReceiveUsesTheSharedCouponRowLockAndReceiptQuery() {
        var couponMapper = mock(CouponMapper.class);
        var receiptMapper = mock(CouponUserMapper.class);
        var receiptService = mock(AppCouponUserService.class);
        var service = new AppCouponServiceImpl();
        ReflectionTestUtils.setField(service, "couponMapper", couponMapper);
        ReflectionTestUtils.setField(service, "couponUserMapper", receiptMapper);
        ReflectionTestUtils.setField(service, "appCouponUserService", receiptService);
        var coupon = availableCoupon(); coupon.setId(8L); coupon.setReceive(2); coupon.setDistribute(8);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(coupon);
        when(receiptMapper.selectIssueReceipts(33, 8)).thenReturn(List.of());
        when(receiptService.save(any(CouponUserDO.class))).thenReturn(true);
        when(couponMapper.updateById(any(CouponDO.class))).thenReturn(1);

        service.receive(33L, 8L, null);

        verify(couponMapper).selectByIdForUpdate(8L);
        verify(receiptMapper).selectIssueReceipts(33, 8);
        verify(receiptService).save(argThat(receipt -> receipt.getUserId() == 33
                && receipt.getCouponId() == 8 && receipt.getStatus() == 0 && receipt.getScore() == null));
        verify(couponMapper).updateById(org.mockito.ArgumentMatchers.<CouponDO>argThat(updated -> updated.getReceive() == 3));
    }

    @Test void sharedPolicyTreatsOnlyNullOrZeroScoreAsFree() {
        CouponDO coupon = availableCoupon();
        assertTrue(CouponReceivePolicy.isSupportedTemplate(coupon)); // Legacy unconfigured score remains free.
        coupon.setScore(0);
        assertTrue(CouponReceivePolicy.isSupportedTemplate(coupon));
        coupon.setScore(1);
        assertFalse(CouponReceivePolicy.isSupportedTemplate(coupon));
        coupon.setScore(-1);
        assertFalse(CouponReceivePolicy.isSupportedTemplate(coupon));
    }

    @Test void appReceiveStillRejectsAnExistingMemberCouponUnderTheLock() {
        var couponMapper = mock(CouponMapper.class);
        var receiptMapper = mock(CouponUserMapper.class);
        var receiptService = mock(AppCouponUserService.class);
        var service = new AppCouponServiceImpl();
        ReflectionTestUtils.setField(service, "couponMapper", couponMapper);
        ReflectionTestUtils.setField(service, "couponUserMapper", receiptMapper);
        ReflectionTestUtils.setField(service, "appCouponUserService", receiptService);
        var coupon = availableCoupon(); coupon.setId(8L); coupon.setReceive(2); coupon.setDistribute(8);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(coupon);
        when(receiptMapper.selectIssueReceipts(33, 8)).thenReturn(List.of(new CouponUserDO()));

        assertThrows(RuntimeException.class, () -> service.receive(33L, 8L, null));
        verify(couponMapper).selectByIdForUpdate(8L);
        verify(receiptService, never()).save(any());
        verify(couponMapper, never()).updateById(any(CouponDO.class));
    }

    @Test void appReceiveRejectsNonzeroScoreByIdOrExchangeCodeWithoutWrites() {
        var couponMapper = mock(CouponMapper.class);
        var receiptMapper = mock(CouponUserMapper.class);
        var receiptService = mock(AppCouponUserService.class);
        var service = new AppCouponServiceImpl();
        ReflectionTestUtils.setField(service, "couponMapper", couponMapper);
        ReflectionTestUtils.setField(service, "couponUserMapper", receiptMapper);
        ReflectionTestUtils.setField(service, "appCouponUserService", receiptService);

        var positive = availableCoupon(); positive.setId(8L); positive.setScore(20);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(positive);
        when(receiptMapper.selectIssueReceipts(33, 8)).thenReturn(List.of());
        assertThrows(RuntimeException.class, () -> service.receive(33L, 8L, null));

        var negative = availableCoupon(); negative.setId(9L); negative.setScore(-1);
        doReturn(List.of(negative)).when(couponMapper).selectByExchangeCodeForUpdate("CODE-9");
        when(receiptMapper.selectIssueReceipts(33, 9)).thenReturn(List.of());
        assertThrows(RuntimeException.class, () -> service.receive(33L, null, "CODE-9"));

        verify(receiptService, never()).save(any(CouponUserDO.class));
        verify(couponMapper, never()).updateById(any(CouponDO.class));
    }

    @Test void appReceiveKeepsNullAndZeroScoreAsFreeCouponCompatibility() {
        var couponMapper = mock(CouponMapper.class);
        var receiptMapper = mock(CouponUserMapper.class);
        var receiptService = mock(AppCouponUserService.class);
        var service = new AppCouponServiceImpl();
        ReflectionTestUtils.setField(service, "couponMapper", couponMapper);
        ReflectionTestUtils.setField(service, "couponUserMapper", receiptMapper);
        ReflectionTestUtils.setField(service, "appCouponUserService", receiptService);
        var coupon = availableCoupon(); coupon.setId(8L); coupon.setScore(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(coupon);
        when(receiptMapper.selectIssueReceipts(33, 8)).thenReturn(List.of());
        when(receiptService.save(any(CouponUserDO.class))).thenReturn(true);
        when(couponMapper.updateById(any(CouponDO.class))).thenReturn(1);

        service.receive(33L, 8L, null);

        verify(receiptService).save(argThat(receipt -> Integer.valueOf(0).equals(receipt.getScore())));
        verify(couponMapper).updateById(org.mockito.ArgumentMatchers.<CouponDO>argThat(updated -> updated.getReceive() == 1));
    }

    @Test void appReceiveRejectsDisabledExpiredAndTakeoutTemplates() {
        var couponMapper = mock(CouponMapper.class);
        var receiptMapper = mock(CouponUserMapper.class);
        var receiptService = mock(AppCouponUserService.class);
        var service = new AppCouponServiceImpl();
        ReflectionTestUtils.setField(service, "couponMapper", couponMapper);
        ReflectionTestUtils.setField(service, "couponUserMapper", receiptMapper);
        ReflectionTestUtils.setField(service, "appCouponUserService", receiptService);

        var disabled = availableCoupon(); disabled.setIsSwitch(0);
        var expired = availableCoupon(); expired.setEndTime(LocalDateTime.now().minusSeconds(1));
        var takeout = availableCoupon(); takeout.setType(2);
        var missingLimit = availableCoupon(); missingLimit.setLimit(null);
        var negativeLimit = availableCoupon(); negativeLimit.setLimit(-1);
        for (CouponDO invalid : List.of(disabled, expired, takeout, missingLimit, negativeLimit)) {
            invalid.setId(8L);
            when(couponMapper.selectByIdForUpdate(8L)).thenReturn(invalid);
            when(receiptMapper.selectIssueReceipts(33, 8)).thenReturn(List.of());
            assertThrows(RuntimeException.class, () -> service.receive(33L, 8L, null));
        }
        verify(receiptService, never()).save(any(CouponUserDO.class));
        verify(couponMapper, never()).updateById(any(CouponDO.class));
    }

    @Test void appDuplicateReceiptKeepsTheExistingAlreadyReceivedResponseBeforeTemplateEligibility() {
        var couponMapper = mock(CouponMapper.class);
        var receiptMapper = mock(CouponUserMapper.class);
        var receiptService = mock(AppCouponUserService.class);
        var service = new AppCouponServiceImpl();
        ReflectionTestUtils.setField(service, "couponMapper", couponMapper);
        ReflectionTestUtils.setField(service, "couponUserMapper", receiptMapper);
        ReflectionTestUtils.setField(service, "appCouponUserService", receiptService);
        var disabled = availableCoupon(); disabled.setId(8L); disabled.setIsSwitch(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(disabled);
        when(receiptMapper.selectIssueReceipts(33, 8)).thenReturn(List.of(new CouponUserDO()));

        var error = assertThrows(RuntimeException.class, () -> service.receive(33L, 8L, null));
        assertTrue(error.getMessage().contains("优惠券已经领取过"));
        verify(receiptService, never()).save(any(CouponUserDO.class));
    }

    @Test void zeroLimitStillAllowsTheExistingSingleReceiptRule() {
        var couponMapper = mock(CouponMapper.class);
        var receiptMapper = mock(CouponUserMapper.class);
        var receiptService = mock(AppCouponUserService.class);
        var service = new AppCouponServiceImpl();
        ReflectionTestUtils.setField(service, "couponMapper", couponMapper);
        ReflectionTestUtils.setField(service, "couponUserMapper", receiptMapper);
        ReflectionTestUtils.setField(service, "appCouponUserService", receiptService);
        var coupon = availableCoupon(); coupon.setId(8L); coupon.setLimit(0); coupon.setReceive(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(coupon);
        when(receiptMapper.selectIssueReceipts(33, 8)).thenReturn(List.of());
        when(receiptService.save(any(CouponUserDO.class))).thenReturn(true);
        when(couponMapper.updateById(any(CouponDO.class))).thenReturn(1);

        service.receive(33L, 8L, null);

        verify(receiptService).save(any(CouponUserDO.class));
        verify(couponMapper).updateById(org.mockito.ArgumentMatchers.<CouponDO>argThat(updated -> updated.getReceive() == 1));
    }

    @Test void activeWindowUsesStrictStartAndEndBoundaries() {
        var now = LocalDateTime.of(2026, 10, 20, 12, 0);
        var coupon = availableCoupon(); coupon.setStartTime(now); coupon.setEndTime(now.plusHours(1));
        assertFalse(CouponReceivePolicy.isActiveAt(coupon, now));
        coupon.setStartTime(now.minusHours(1)); coupon.setEndTime(now);
        assertFalse(CouponReceivePolicy.isActiveAt(coupon, now));
        coupon.setEndTime(now.plusHours(1));
        assertTrue(CouponReceivePolicy.isActiveAt(coupon, now));
    }

    private static CouponDO availableCoupon() {
        var coupon = new CouponDO();
        coupon.setType(0); coupon.setIsSwitch(1); coupon.setLimit(0);
        coupon.setTitle("Offer"); coupon.setLeast(new BigDecimal("0")); coupon.setValue(new BigDecimal("0"));
        coupon.setStartTime(LocalDateTime.now().minusMinutes(1));
        coupon.setEndTime(LocalDateTime.now().plusHours(1));
        coupon.setReceive(0); coupon.setDistribute(8);
        return coupon;
    }
}
