package co.yixiang.yshop.module.bar.controller.admin;

import co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.bar.service.BarAccess;
import co.yixiang.yshop.module.bar.service.BarBattlesService;
import co.yixiang.yshop.module.bar.service.BarShopService;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BarManagementContextControllerTest {

    private static final Long ADMIN = 9001L;
    private static final Long SHOP = 1001L;
    private static final Long OTHER_SHOP = 1002L;

    @Test
    void returnsOnlyActiveBarShopsInConfiguredScopeAndEffectiveBarPermissions() throws Exception {
        var security = mock(SecurityFrameworkService.class);
        when(security.hasPermission("bar:asset:read")).thenReturn(true);
        when(security.hasPermission("bar:wine:read")).thenReturn(true);
        var access = new BarAccess(security);
        access.setAdminShops(Map.of(ADMIN, Set.of(SHOP)));
        var shops = mock(BarShopService.class);
        when(shops.shops()).thenReturn(List.of(
                Map.of("id", SHOP, "name", "海珠店"),
                Map.of("id", OTHER_SHOP, "name", "其他店")));
        var controller = controller(access, shops, mock(BarBattlesService.class));

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            var result = controller.managementContext();

            assertTrue(result.isSuccess());
            assertEquals(List.of(new BarAdminController.ManagementShopVO(SHOP, "海珠店")), result.getData().shops());
            assertEquals(List.of("bar:asset:read", "bar:wine:read"), result.getData().permissions());
            assertFalse(result.getData().globalSchedule());
        }
    }

    @Test
    void superAdminSeesAllActiveBarShopsAndGlobalScheduleRequiresScoreReadAndWrite() throws Exception {
        var security = mock(SecurityFrameworkService.class);
        when(security.hasRole("super_admin")).thenReturn(true);
        when(security.hasPermission("bar:score:read")).thenReturn(true);
        when(security.hasPermission("bar:score:write")).thenReturn(true);
        var access = new BarAccess(security);
        var shops = mock(BarShopService.class);
        when(shops.shops()).thenReturn(List.of(
                Map.of("id", SHOP, "name", "海珠店"),
                Map.of("id", OTHER_SHOP, "name", "其他店")));
        var controller = controller(access, shops, mock(BarBattlesService.class));

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            var result = controller.managementContext();

            assertEquals(List.of(
                    new BarAdminController.ManagementShopVO(SHOP, "海珠店"),
                    new BarAdminController.ManagementShopVO(OTHER_SHOP, "其他店")), result.getData().shops());
            assertTrue(result.getData().globalSchedule());
        }
    }

    @Test
    void rejectsUsersWithoutAnyBarPermissionBeforeReadingShopList() throws Exception {
        var security = mock(SecurityFrameworkService.class);
        var access = new BarAccess(security);
        var shops = mock(BarShopService.class);
        var controller = controller(access, shops, mock(BarBattlesService.class));

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            assertThrows(RuntimeException.class, controller::managementContext);
            verifyNoInteractions(shops);
        }
    }

    @Test
    void managementMappingIsExplicitAndAmbiguousOrMissingMappingStaysUnavailable() throws Exception {
        var security = mock(SecurityFrameworkService.class);
        when(security.hasPermission("bar:asset:read")).thenReturn(true);
        var access = new BarAccess(security);
        access.setAdminShops(Map.of(ADMIN, Set.of(SHOP)));
        var shops = mock(BarShopService.class);
        var controller = controller(access, shops, mock(BarBattlesService.class));
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            when(shops.shops()).thenReturn(List.of(Map.of("id",SHOP,"name","本店","mallShopId",2L)));
            assertEquals(2L, controller.managementContext().getData().shops().get(0).mallShopId());
            when(shops.shops()).thenReturn(List.of(Map.of("id",SHOP,"name","本店","mallShopId",2L),Map.of("id",OTHER_SHOP,"mallShopId",2L)));
            assertNull(controller.managementContext().getData().shops().get(0).mallShopId());
            when(shops.shops()).thenReturn(List.of(Map.of("id",SHOP,"name","本店")));
            assertNull(controller.managementContext().getData().shops().get(0).mallShopId());
        }
    }

    @Test
    void tablesReadRequiresExistingTablePermissionAndShopScope() throws Exception {
        var security = mock(SecurityFrameworkService.class);
        when(security.hasPermission("bar:table:write")).thenReturn(true);
        var access = new BarAccess(security);
        access.setAdminShops(Map.of(ADMIN, Set.of(SHOP)));
        var shops = mock(BarShopService.class);
        var battles = mock(BarBattlesService.class);
        var expected = new BarBattlesService.TableVO(1L, "T1", "1号桌", 0, List.of());
        when(battles.view(SHOP)).thenReturn(new BarBattlesService.BattlesVO(List.of(expected)));
        var controller = controller(access, shops, battles);

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            assertEquals(List.of(expected), controller.tables(SHOP).getData());
            assertThrows(RuntimeException.class, () -> controller.tables(OTHER_SHOP));
            verify(battles, times(1)).view(SHOP);
            verifyNoMoreInteractions(battles);
        }
    }

    private BarAdminController controller(BarAccess access, BarShopService shops,
                                          BarBattlesService battles) throws Exception {
        var constructor = BarAdminController.class.getConstructors()[0];
        List<Object> args = new ArrayList<>();
        for (Class<?> type : constructor.getParameterTypes()) {
            if (type == BarAccess.class) args.add(access);
            else if (type == BarShopService.class) args.add(shops);
            else if (type == BarBattlesService.class) args.add(battles);
            else args.add(mock(type));
        }
        return (BarAdminController) constructor.newInstance(args.toArray());
    }

    @Test void cardPriceWriteRequiresPermissionAndBarScopeBeforeUsingMappedMallShop() throws Exception {
        var security = mock(SecurityFrameworkService.class);
        var access = new BarAccess(security);
        access.setAdminShops(Map.of(ADMIN,Set.of(SHOP)));
        var shops = mock(BarShopService.class);
        when(shops.shops()).thenReturn(List.of(Map.of("id",SHOP,"mallShopId",2L)));
        var prices = mock(co.yixiang.yshop.module.order.api.OrderSkuWaterCardPriceApi.class);
        var controller = controller(access,shops,mock(BarBattlesService.class));
        org.springframework.test.util.ReflectionTestUtils.setField(controller,"waterCardPrices",prices);
        try(var auth=mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            assertThrows(RuntimeException.class,()->controller.setWaterCardPrice(new BarAdminController.WaterCardPriceReqVO(SHOP,7L,15)));
            verifyNoInteractions(prices,shops);
            when(security.hasPermission("shop:store-product:update")).thenReturn(true);
            assertThrows(RuntimeException.class,()->controller.setWaterCardPrice(new BarAdminController.WaterCardPriceReqVO(OTHER_SHOP,7L,15)));
            verifyNoInteractions(prices,shops);
            assertTrue(controller.setWaterCardPrice(new BarAdminController.WaterCardPriceReqVO(SHOP,7L,null)).getData());
            verify(prices).update(2L,7L,null);
            verify(shops).lockShop(SHOP);
            clearInvocations(prices);
            when(shops.shops()).thenReturn(List.of(Map.of("id",SHOP,"mallShopId",2L),Map.of("id",OTHER_SHOP,"mallShopId",2L)));
            assertThrows(RuntimeException.class,()->controller.setWaterCardPrice(new BarAdminController.WaterCardPriceReqVO(SHOP,7L,15)));
            verifyNoInteractions(prices);
        }
    }

    @Test void permanentQrRequiresTablePermissionAndShopScope() throws Exception {
        var security=mock(SecurityFrameworkService.class);
        var access=new BarAccess(security);access.setAdminShops(Map.of(ADMIN,Set.of(SHOP)));
        var service=mock(co.yixiang.yshop.module.bar.service.BarAdmissionService.class);
        var controller=controller(access,mock(BarShopService.class),mock(BarBattlesService.class));
        org.springframework.test.util.ReflectionTestUtils.setField(controller,"admissionService",service);
        try(var auth=mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            assertThrows(RuntimeException.class,()->controller.admissionQr(SHOP,1L,0));
            when(security.hasPermission("bar:table:write")).thenReturn(true);
            assertThrows(RuntimeException.class,()->controller.admissionQr(OTHER_SHOP,1L,0));
            verifyNoInteractions(service);
            when(service.longLivedToken(SHOP,1L,0)).thenReturn("synthetic-token");
            assertEquals("synthetic-token",controller.admissionQr(SHOP,1L,0).getData().get("token"));
        }
    }
}
