package co.yixiang.yshop.module.coupon.service.couponuser;

import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo.CouponUserIssueReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo.CouponUserPageReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo.CouponUserExportReqVO;
import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;
import co.yixiang.yshop.module.coupon.dal.dataobject.couponuser.CouponUserDO;
import co.yixiang.yshop.module.coupon.dal.mysql.coupon.CouponMapper;
import co.yixiang.yshop.module.coupon.dal.mysql.couponuser.CouponUserMapper;
import co.yixiang.yshop.module.coupon.service.scope.CouponShopScope;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.dal.mysql.storeshop.StoreShopMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class CouponUserIssueServiceTest {
    private final CouponUserMapper userMapper = mock(CouponUserMapper.class);
    private final CouponMapper couponMapper = mock(CouponMapper.class);
    private final StoreShopMapper storeShopMapper = mock(StoreShopMapper.class);
    private final MemberUserApi memberApi = mock(MemberUserApi.class);
    private final CouponShopScope shopScope = mock(CouponShopScope.class);
    private final CouponUserServiceImpl service = new CouponUserServiceImpl();

    @BeforeEach void setUp() {
        ReflectionTestUtils.setField(service, "userMapper", userMapper);
        ReflectionTestUtils.setField(service, "couponMapper", couponMapper);
        ReflectionTestUtils.setField(service, "storeShopMapper", storeShopMapper);
        ReflectionTestUtils.setField(service, "memberUserApi", memberApi);
        ReflectionTestUtils.setField(service, "shopScope", shopScope);
        when(shopScope.requireAuthorizedMallShop(2L)).thenReturn(2L);
        when(shopScope.requireSoleAuthorizedMallShop()).thenReturn(2L);
        when(shopScope.templateAppliesTo("0", 2L, true)).thenReturn(true);
        var shop = new StoreShopDO(); shop.setId(2L); shop.setName("River Shop");
        when(storeShopMapper.selectById(2L)).thenReturn(shop);
        var member = new MemberUserRespDTO(); member.setId(33L); member.setTenantId(7L); member.setStatus(0);
        when(memberApi.getUser(33L)).thenReturn(member);
        when(userMapper.selectIssueReceipts(anyInt(), anyInt())).thenReturn(List.of());
    }

    @Test void issuesOnlyServerSnapshotForAuthorizedShopAndIncrementsOnce() {
        CouponDO template = template();
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(template);
        when(userMapper.insert(any(CouponUserDO.class))).thenAnswer(invocation -> {
            CouponUserDO receipt = invocation.getArgument(0); receipt.setId(71); return 1;
        });
        when(couponMapper.updateById(any(CouponDO.class))).thenReturn(1);

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            var response = service.issue(request());
            assertEquals(71, response.id());
            assertFalse(response.alreadyReceived());
        }

        var receipt = org.mockito.ArgumentCaptor.forClass(CouponUserDO.class);
        verify(userMapper).insert(receipt.capture());
        CouponUserDO snapshot = receipt.getValue();
        assertEquals("2", snapshot.getShopId());
        assertEquals("River Shop", snapshot.getShopName());
        assertEquals("Dinner offer", snapshot.getTitle());
        assertEquals(new BigDecimal("10.00"), snapshot.getValue());
        assertEquals(33, snapshot.getUserId());
        assertEquals(8, snapshot.getCouponId());
        assertEquals(0, snapshot.getStatus());
        assertNull(snapshot.getExchangeCode());
        assertEquals(4, template.getReceive());
    }

    @Test void sameStoreRetryReturnsExistingReceiptWithoutConsumingAnotherUnit() {
        CouponDO template = template(); template.setReceive(10); template.setDistribute(10);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(template);
        CouponUserDO existing = new CouponUserDO(); existing.setId(91); existing.setUserId(33);
        existing.setCouponId(8); existing.setShopId("2");
        when(userMapper.selectIssueReceipts(33, 8)).thenReturn(List.of(existing));

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            var response = service.issue(request());
            assertEquals(91, response.id());
            assertTrue(response.alreadyReceived());
        }
        verify(userMapper, never()).insert(org.mockito.ArgumentMatchers.<CouponUserDO>any());
        verify(couponMapper, never()).updateById(any(CouponDO.class));
    }

    @Test void staffIssueRejectsNonzeroScoreTemplateWithoutReceiptOrCounterWrite() {
        CouponDO template = template(); template.setScore(5);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(template);

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            assertThrows(RuntimeException.class, () -> service.issue(request()));
        }

        verify(userMapper, never()).insert(any(CouponUserDO.class));
        verify(couponMapper, never()).updateById(any(CouponDO.class));
        assertEquals(3, template.getReceive());
    }

    @Test void staffIssueAllowsExplicitZeroScoreTemplate() {
        CouponDO template = template(); template.setScore(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(template);
        when(userMapper.insert(any(CouponUserDO.class))).thenAnswer(invocation -> {
            CouponUserDO receipt = invocation.getArgument(0); receipt.setId(72); return 1;
        });
        when(couponMapper.updateById(any(CouponDO.class))).thenReturn(1);

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            var response = service.issue(request());
            assertEquals(72, response.id());
            assertFalse(response.alreadyReceived());
        }

        verify(userMapper).insert(org.mockito.ArgumentMatchers.<CouponUserDO>argThat(receipt -> Integer.valueOf(0).equals(receipt.getScore())));
        verify(couponMapper).updateById(org.mockito.ArgumentMatchers.<CouponDO>argThat(updated -> updated.getReceive() == 4));
    }

    @Test void oldUnscopedOrDuplicateReceiptsCannotBeReportedAsSuccessfulIssue() {
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(template());
        CouponUserDO unscoped = new CouponUserDO(); unscoped.setId(91); unscoped.setUserId(33);
        unscoped.setCouponId(8); unscoped.setShopId("0");
        when(userMapper.selectIssueReceipts(33, 8)).thenReturn(List.of(unscoped));
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            assertThrows(RuntimeException.class, () -> service.issue(request()));
        }
        verify(userMapper, never()).insert(org.mockito.ArgumentMatchers.<CouponUserDO>any());
        verify(couponMapper, never()).updateById(any(CouponDO.class));

        when(userMapper.selectIssueReceipts(33, 8)).thenReturn(List.of(unscoped, unscoped));
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            assertThrows(RuntimeException.class, () -> service.issue(request()));
        }
    }

    @Test void tenantStatusTypeScopeAndInvalidTemplateDataFailBeforeWrites() {
        var login = admin();
        var wrongTenant = new MemberUserRespDTO(); wrongTenant.setId(33L); wrongTenant.setTenantId(8L); wrongTenant.setStatus(0);
        when(memberApi.getUser(33L)).thenReturn(wrongTenant);
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(login);
            assertThrows(RuntimeException.class, () -> service.issue(request()));
        }
        verify(couponMapper, never()).selectByIdForUpdate(anyLong());

        var member = new MemberUserRespDTO(); member.setId(33L); member.setTenantId(7L); member.setStatus(1);
        when(memberApi.getUser(33L)).thenReturn(member);
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(login);
            assertThrows(RuntimeException.class, () -> service.issue(request()));
        }

        when(memberApi.getUser(33L)).thenReturn(enabledMember());
        var wrongId = enabledMember(); wrongId.setId(34L);
        when(memberApi.getUser(33L)).thenReturn(wrongId);
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(login);
            assertThrows(RuntimeException.class, () -> service.issue(request()));
        }

        when(memberApi.getUser(33L)).thenReturn(enabledMember());
        var badType = template(); badType.setType(2);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(badType);
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(login);
            assertThrows(RuntimeException.class, () -> service.issue(request()));
        }
        verify(userMapper, never()).insert(org.mockito.ArgumentMatchers.<CouponUserDO>any());
        verify(couponMapper, never()).updateById(any(CouponDO.class));

        CouponDO badShop = template(); badShop.setShopId("2,2");
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(badShop);
        when(shopScope.templateAppliesTo("2,2", 2L, true)).thenReturn(false);
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(login);
            assertThrows(RuntimeException.class, () -> service.issue(request()));
        }
    }

    @Test void exhaustedAndMalformedInventoryOrLimitValuesFailClosed() {
        var exhausted = template(); exhausted.setReceive(12); exhausted.setDistribute(12);
        var missingLimit = template(); missingLimit.setLimit(null);
        var negativeLimit = template(); negativeLimit.setLimit(-1);
        var negativeReceive = template(); negativeReceive.setReceive(-1);
        for (CouponDO invalid : List.of(exhausted, missingLimit, negativeLimit, negativeReceive)) {
            when(couponMapper.selectByIdForUpdate(8L)).thenReturn(invalid);
            when(userMapper.selectIssueReceipts(33, 8)).thenReturn(List.of());
            try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
                auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
                assertThrows(RuntimeException.class, () -> service.issue(request()));
            }
        }
        verify(userMapper, never()).insert(org.mockito.ArgumentMatchers.<CouponUserDO>any());
        verify(couponMapper, never()).updateById(any(CouponDO.class));
    }

    @Test void expiredDisabledAndExhaustedTemplatesAreRejectedButLimitZeroStillMeansOneReceipt() {
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(template());
        when(userMapper.insert(any(CouponUserDO.class))).thenAnswer(invocation -> {
            CouponUserDO receipt = invocation.getArgument(0); receipt.setId(71); return 1;
        });
        when(couponMapper.updateById(any(CouponDO.class))).thenReturn(1);

        CouponDO zeroLimit = template(); zeroLimit.setLimit(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(zeroLimit);
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            assertFalse(service.issue(request()).alreadyReceived());
        }
        verify(userMapper).insert(any(CouponUserDO.class));
        verify(couponMapper).updateById(org.mockito.ArgumentMatchers.<CouponDO>argThat(c -> c.getReceive() == 4));

        var expired = template(); expired.setEndTime(LocalDateTime.now().minusMinutes(1));
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(expired);
        when(userMapper.selectIssueReceipts(33, 8)).thenReturn(List.of());
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            assertThrows(RuntimeException.class, () -> service.issue(request()));
        }

        var disabled = template(); disabled.setIsSwitch(0);
        when(couponMapper.selectByIdForUpdate(8L)).thenReturn(disabled);
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            assertThrows(RuntimeException.class, () -> service.issue(request()));
        }
        verify(userMapper, times(1)).insert(any(CouponUserDO.class));
    }

    @Test void rejectsNonAdminAndUnrepresentableStorageIdsAndDisablesLegacySnapshotCrud() {
        var memberLogin = admin(); memberLogin.setUserType(1);
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(memberLogin);
            assertThrows(RuntimeException.class, () -> service.issue(request()));
            var oversized = request(); oversized.setUserId((long) Integer.MAX_VALUE + 1);
            assertThrows(RuntimeException.class, () -> service.issue(oversized));
            assertThrows(RuntimeException.class, () -> service.createUser(null));
            assertThrows(RuntimeException.class, () -> service.updateUser(null));
            assertThrows(RuntimeException.class, () -> service.deleteUser(1));
        }
        verify(userMapper, never()).insert(org.mockito.ArgumentMatchers.<CouponUserDO>any());
    }

    @Test void receiptReadsAlwaysReplaceClientShopFilterWithTheUniqueAuthorizedMallShop() {
        var page = new CouponUserPageReqVO(); page.setShopId("999");
        when(userMapper.selectPage(page)).thenReturn(null);
        var export = new CouponUserExportReqVO(); export.setShopId("0");
        when(userMapper.selectList(export)).thenReturn(List.of());
        when(userMapper.selectById(99)).thenReturn(null);
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            service.getUserPage(page);
            service.getUserList(export);
            assertThrows(RuntimeException.class, () -> service.getUser(99));
        }
        assertEquals("2", page.getShopId());
        assertEquals("2", export.getShopId());
        verify(userMapper).selectPage(page);
        verify(userMapper).selectList(export);
    }

    private static CouponUserIssueReqVO request() {
        var req = new CouponUserIssueReqVO(); req.setCouponId(8L); req.setUserId(33L); req.setMallShopId(2L); return req;
    }

    private static LoginUser admin() {
        var login = new LoginUser(); login.setId(9L); login.setTenantId(7L); login.setUserType(2); return login;
    }

    private static MemberUserRespDTO enabledMember() {
        var member = new MemberUserRespDTO(); member.setId(33L); member.setTenantId(7L); member.setStatus(0); return member;
    }

    private static CouponDO template() {
        var coupon = new CouponDO(); coupon.setId(8L); coupon.setShopId("0"); coupon.setTitle("Dinner offer");
        coupon.setIsSwitch(1); coupon.setLeast(new BigDecimal("20.00")); coupon.setValue(new BigDecimal("10.00"));
        coupon.setStartTime(LocalDateTime.now().minusHours(1)); coupon.setEndTime(LocalDateTime.now().plusHours(1));
        coupon.setType(0); coupon.setReceive(3); coupon.setDistribute(12); coupon.setLimit(1); return coupon;
    }
}
