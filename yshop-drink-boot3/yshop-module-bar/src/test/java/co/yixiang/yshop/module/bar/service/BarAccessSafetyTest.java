package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BarAccessSafetyTest {
    @Test void permissionAndShopScopeBothRequired(){
        var security=mock(SecurityFrameworkService.class);var access=new BarAccess(security);
        try(var auth=mockStatic(SecurityFrameworkUtils.class)){
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(9001L);
            when(security.hasPermission("bar:asset:write")).thenReturn(true);
            assertThrows(RuntimeException.class,()->access.require("bar:asset:write",1001L));
            access.setAdminShops(Map.of(9001L,Set.of(1001L)));
            assertDoesNotThrow(()->access.require("bar:asset:write",1001L));
            assertThrows(RuntimeException.class,()->access.require("bar:asset:write",1002L));
            when(security.hasPermission("bar:asset:write")).thenReturn(false);
            assertThrows(RuntimeException.class,()->access.require("bar:asset:write",1001L));
        }
    }
    @Test void superAdminStillRequiresAnAuthenticatedPermission(){
        var security=mock(SecurityFrameworkService.class);var access=new BarAccess(security);
        when(security.hasRole("super_admin")).thenReturn(true);when(security.hasPermission("bar:asset:write")).thenReturn(true);
        try(var auth=mockStatic(SecurityFrameworkUtils.class)){
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(null);
            assertThrows(RuntimeException.class,()->access.require("bar:asset:write",1001L));
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(1L);
            assertDoesNotThrow(()->access.require("bar:asset:write",1001L));
        }
    }
    @Test void developmentMockMustStayOnLoopback(){
        var env=new MockEnvironment();env.setActiveProfiles("local");env.setProperty("yshop.security.mock-enable","true");
        env.setProperty("server.address","0.0.0.0");assertThrows(IllegalStateException.class,()->new BarSafetyConfiguration(env).afterSingletonsInstantiated());
        env.setProperty("server.address","127.0.0.1");assertDoesNotThrow(()->new BarSafetyConfiguration(env).afterSingletonsInstantiated());
    }
    @Test void productionRejectsMockAndMissingPrivateQrKey(){
        var env=new MockEnvironment();env.setActiveProfiles("prod");env.setProperty("server.address","127.0.0.1");
        assertThrows(IllegalStateException.class,()->new BarSafetyConfiguration(env).afterSingletonsInstantiated());
        env.setProperty("yshop.bar.qr-secret",UUID.randomUUID().toString());
        assertDoesNotThrow(()->new BarSafetyConfiguration(env).afterSingletonsInstantiated());
        env.setProperty("yshop.security.mock-enable","true");assertThrows(IllegalStateException.class,()->new BarSafetyConfiguration(env).afterSingletonsInstantiated());
    }
}
