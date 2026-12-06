package co.yixiang.yshop.module.coupon.service.scope;

import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.order.enums.AdminShopScope;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class CouponShopScopeTest {
    @Test void requiresAnExplicitAuthorizedMappingAndNeverUsesSuperAdminAsShopFallback() {
        var fallback = mock(AdminShopScope.class);
        when(fallback.allowedShops(9L)).thenReturn(Set.of());
        when(fallback.isSuperAdmin(9L)).thenReturn(true);
        var scope = new CouponShopScope(List.of(fallback));
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            assertThrows(RuntimeException.class, () -> scope.requireAuthorizedMallShop(2L));
            assertThrows(RuntimeException.class, scope::requireSoleAuthorizedMallShop);
        }
    }

    @Test void requiresUniqueMappingForRequestedStoreAndSoleReadScope() {
        var scope1 = mappedScope(Set.of(1001L), 2L);
        var scope = new CouponShopScope(List.of(scope1));
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            assertEquals(2L, scope.requireAuthorizedMallShop(2L));
            assertEquals(2L, scope.requireSoleAuthorizedMallShop());
            assertThrows(RuntimeException.class, () -> scope.requireAuthorizedMallShop(3L));
        }

        var ambiguous = new CouponShopScope(List.of(mappedScope(Set.of(1001L, 1002L), 2L)));
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            assertThrows(RuntimeException.class, () -> ambiguous.requireAuthorizedMallShop(2L));
            assertThrows(RuntimeException.class, ambiguous::requireSoleAuthorizedMallShop);
        }
    }

    @Test void oneBrokenExplicitGrantInvalidatesTheWholeScope() {
        var scope = mock(AdminShopScope.class);
        when(scope.allowedShops(9L)).thenReturn(Set.of(1001L, 1002L));
        when(scope.canManageShop(9L, 1001L)).thenReturn(true);
        when(scope.canManageShop(9L, 1002L)).thenReturn(true);
        when(scope.resolveMallShopId(1001L)).thenReturn(2L);
        when(scope.resolveMallShopId(1002L)).thenThrow(new RuntimeException("stale mapping"));
        var couponScope = new CouponShopScope(List.of(scope));

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            assertThrows(RuntimeException.class, () -> couponScope.requireAuthorizedMallShop(2L));
            assertThrows(RuntimeException.class, couponScope::requireSoleAuthorizedMallShop);
        }
    }

    @Test void malformedAndDuplicateTemplateStoreIdsFailClosedButCommonTemplateCanBeScoped() {
        var scope = new CouponShopScope(List.of());
        assertTrue(scope.templateAppliesTo("0", 2L, true));
        assertFalse(scope.templateAppliesTo("0", 2L, false));
        assertTrue(scope.templateAppliesTo("2,3", 2L, true));
        assertFalse(scope.templateAppliesTo("2,2", 2L, true));
        assertFalse(scope.templateAppliesTo("0,2", 2L, true));
        assertFalse(scope.templateAppliesTo("02", 2L, true));
        assertFalse(scope.templateAppliesTo("2,", 2L, true));
        assertFalse(scope.templateAppliesTo(null, 2L, true));
    }

    private static AdminShopScope mappedScope(Set<Long> barShops, Long mallShopId) {
        var scope = mock(AdminShopScope.class);
        when(scope.allowedShops(9L)).thenReturn(barShops);
        for (Long barShop : barShops) {
            when(scope.canManageShop(9L, barShop)).thenReturn(true);
            when(scope.resolveMallShopId(barShop)).thenReturn(mallShopId);
        }
        return scope;
    }

    private static LoginUser admin() {
        var user = new LoginUser(); user.setId(9L); user.setUserType(2); user.setTenantId(7L); return user;
    }
}
