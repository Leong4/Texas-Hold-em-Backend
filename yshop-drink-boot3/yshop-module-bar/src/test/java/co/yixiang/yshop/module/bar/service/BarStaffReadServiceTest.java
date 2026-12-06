package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import co.yixiang.yshop.module.order.api.StaffOrderReadApi;
import co.yixiang.yshop.module.product.api.product.StaffInventoryReadApi;
import co.yixiang.yshop.module.system.api.permission.PermissionApi;
import co.yixiang.yshop.module.system.api.user.AdminUserApi;
import co.yixiang.yshop.module.system.api.user.dto.AdminUserRespDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static co.yixiang.yshop.module.bar.service.BarStaffReadService.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BarStaffReadServiceTest {
    private static final long MEMBER = 33L, ADMIN = 9003L, TENANT = 1L, SHOP = 1001L, MALL = 4L;
    private BarStaffProperties properties;
    private BarAccess access;
    private BarShopService shops;
    private MemberUserApi members;
    private AdminUserApi admins;
    private PermissionApi permissions;
    private StaffOrderReadApi orders;
    private StaffInventoryReadApi inventory;
    private BarStaffReadService service;
    private LoginUser login;
    private MockedStatic<SecurityFrameworkUtils> security;

    @BeforeEach void setup() {
        properties = new BarStaffProperties(); properties.setEnabled(true);
        var binding = new BarStaffProperties.Binding();
        binding.setAdminUserId(ADMIN); binding.setTenantId(TENANT);
        properties.setBindings(Map.of(MEMBER, binding));
        access = new BarAccess(mock(SecurityFrameworkService.class));
        access.setAdminShops(Map.of(ADMIN, Set.of(SHOP)));
        shops = mock(BarShopService.class);
        when(shops.shops()).thenReturn(List.of(row(SHOP, MALL), row(1002L, 5L)));
        members = mock(MemberUserApi.class);
        var member = new MemberUserRespDTO(); member.setId(MEMBER); member.setTenantId(TENANT); member.setStatus(0);
        when(members.getUser(MEMBER)).thenReturn(member);
        admins = mock(AdminUserApi.class);
        var admin = new AdminUserRespDTO(); admin.setId(ADMIN); admin.setTenantId(TENANT); admin.setStatus(0);
        when(admins.getUser(ADMIN)).thenReturn(admin);
        permissions = mock(PermissionApi.class);
        when(permissions.hasAnyPermissions(ADMIN, "order:store-order:query")).thenReturn(true);
        when(permissions.hasAnyPermissions(ADMIN, "shop:store-product:query")).thenReturn(true);
        orders = mock(StaffOrderReadApi.class); inventory = mock(StaffInventoryReadApi.class);
        service = new BarStaffReadService(properties, access, shops, members, admins, permissions, orders, inventory);
        login = new LoginUser().setId(MEMBER).setTenantId(TENANT).setUserType(UserTypeEnum.MEMBER.getValue());
        security = mockStatic(SecurityFrameworkUtils.class);
        security.when(SecurityFrameworkUtils::getLoginUser).thenAnswer(ignored -> login);
    }
    @AfterEach void close() { security.close(); }
    private static Map<String, Object> row(long bar, long mall) { return Map.of("id", bar, "name", "本店", "mallShopId", mall); }
    private void assertDenied() {
        assertFalse(service.context().staff());
        assertEquals(List.of(), service.context().shops());
        assertEquals(List.of(), service.context().capabilities());
        var failure = assertThrows(ServiceException.class, () -> service.orders(SHOP, new PageParam()));
        assertEquals(403, failure.getCode());
        assertThrows(ServiceException.class, () -> service.inventory(SHOP, new PageParam()));
        verifyNoInteractions(orders, inventory);
    }

    @Test void disabledByDefaultAndUnboundMemberCannotSeeStaffData() {
        assertFalse(new BarStaffProperties().isEnabled());
        properties.setEnabled(false); assertDenied();
        properties.setEnabled(true); properties.setBindings(Map.of()); assertDenied();
        verifyNoInteractions(members, admins, permissions, shops);
    }
    @Test void absentOrAdminIdentityAndMissingTenantNeverBecomeMemberStaff() {
        login = null; assertDenied();
        login = new LoginUser().setId(MEMBER).setTenantId(TENANT).setUserType(UserTypeEnum.ADMIN.getValue()); assertDenied();
        login.setUserType(UserTypeEnum.MEMBER.getValue()).setTenantId(null); assertDenied();
        login.setTenantId(2L); assertDenied();
        verifyNoInteractions(members, admins, permissions, shops);
    }
    @Test void matchingNumericAdminIdDoesNotBindAnUnboundMember() {
        login.setId(ADMIN); assertDenied();
        verifyNoInteractions(members, admins, permissions, shops);
    }
    @Test void explicitAccountTenantAndIdChecksDoNotDependOnDatabaseTenantFilter() {
        var member = members.getUser(MEMBER);
        member.setTenantId(2L); assertDenied();
        member.setTenantId(null); assertDenied();
        member.setTenantId(TENANT); member.setId(99L); assertDenied();
        member.setId(MEMBER);
        var admin = admins.getUser(ADMIN);
        admin.setTenantId(2L); assertDenied();
        admin.setTenantId(null); assertDenied();
        admin.setTenantId(TENANT); admin.setId(99L); assertDenied();
        verifyNoInteractions(permissions, shops);
    }
    @Test void missingOrDisabledMemberRevokesAccess() {
        when(members.getUser(MEMBER)).thenReturn(null); assertDenied();
        var disabled = new MemberUserRespDTO(); disabled.setId(MEMBER); disabled.setStatus(1);
        when(members.getUser(MEMBER)).thenReturn(disabled); assertDenied();
        disabled.setStatus(null); assertDenied();
        verifyNoInteractions(admins, permissions, shops);
    }
    @Test void missingOrDisabledAdminRevokesAccess() {
        when(admins.getUser(ADMIN)).thenReturn(null); assertDenied();
        var disabled = new AdminUserRespDTO(); disabled.setId(ADMIN); disabled.setStatus(1);
        when(admins.getUser(ADMIN)).thenReturn(disabled); assertDenied();
        disabled.setStatus(null); assertDenied();
        verifyNoInteractions(permissions, shops);
    }
    @Test void missingExplicitShopScopeHasNoSuperAdminBypass() {
        access.setAdminShops(Map.of()); assertDenied();
        verifyNoInteractions(permissions, shops);
    }
    @Test void contextContainsOnlyAllowedShopAndPublicCapabilities() {
        assertEquals(new Context(true, List.of(new Shop(SHOP, "本店")), List.of(ORDERS_READ, INVENTORY_READ)), service.context());
        assertEquals(List.of("staff", "shops", "capabilities"),
                java.util.Arrays.stream(Context.class.getRecordComponents()).map(java.lang.reflect.RecordComponent::getName).toList());
        verify(permissions).hasAnyPermissions(ADMIN, "order:store-order:query");
    }
    @Test void queriesOnlyMappedMallIdAndRejectsOtherShopBeforeReadingOrders() {
        var page = new PageParam();
        var expected = new PageResult<StaffOrderReadApi.Row>(List.of(), 0L);
        when(orders.page(MALL, page)).thenReturn(expected);
        assertSame(expected, service.orders(SHOP, page));
        for (Long shop : new Long[]{null, 0L, -1L, 1002L, MALL}) {
            assertThrows(ServiceException.class, () -> service.orders(shop, page));
        }
        verify(orders, times(1)).page(MALL, page); verifyNoMoreInteractions(orders);
    }
    @Test void stockAndOrderPermissionsAreIndependentAndRechecked() {
        when(permissions.hasAnyPermissions(ADMIN, "order:store-order:query")).thenReturn(false);
        assertEquals(List.of(INVENTORY_READ), service.context().capabilities());
        assertThrows(ServiceException.class, () -> service.orders(SHOP, new PageParam()));
        var page = new PageParam();
        var expected = new PageResult<StaffInventoryReadApi.Row>(List.of(), 0L);
        when(inventory.page(MALL, page)).thenReturn(expected);
        assertSame(expected, service.inventory(SHOP, page));
        when(permissions.hasAnyPermissions(ADMIN, "shop:store-product:query")).thenReturn(false);
        clearInvocations(inventory);
        assertDenied();
        // The one earlier authorized inventory query is the only data read.
    }
    @Test void revokingShopAssignmentOrBindingAffectsNextRequest() {
        assertTrue(service.context().staff());
        access.setAdminShops(Map.of()); assertDenied();
        access.setAdminShops(Map.of(ADMIN, Set.of(SHOP)));
        properties.setBindings(Map.of()); assertDenied();
    }
    @Test void ambiguousMallMappingDeniedEvenIfOtherDuplicateShopNotAssigned() {
        when(shops.shops()).thenReturn(List.of(row(SHOP, MALL), row(1002L, MALL))); assertDenied();
        when(shops.shops()).thenReturn(List.of(row(SHOP, MALL), row(SHOP, 5L))); assertDenied();
    }
    @Test void missingInactiveOrMalformedMappingsCannotReadAnyShop() {
        when(shops.shops()).thenReturn(List.of(row(1002L, 5L))); assertDenied();
        when(shops.shops()).thenReturn(List.of(Map.of("id", SHOP, "mallShopId", new java.math.BigDecimal("4.5")))); assertDenied();
        when(shops.shops()).thenReturn(List.of(Map.of("id", SHOP, "name", "本店"))); assertDenied();
    }
    @Test void exportAndOversizedOrEmptyPagesAreRejectedBeforeApi() {
        var page = new PageParam();
        for (Integer size : new Integer[]{null, -1, 0, 51, 100}) {
            page.setPageSize(size);
            assertEquals(400, assertThrows(ServiceException.class, () -> service.orders(SHOP, page)).getCode());
        }
        page.setPageSize(10); page.setPageNo(0);
        assertThrows(ServiceException.class, () -> service.inventory(SHOP, page));
        assertThrows(ServiceException.class, () -> service.orders(SHOP, null));
        verifyNoInteractions(orders, inventory);
    }
}
