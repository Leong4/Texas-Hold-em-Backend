package co.yixiang.yshop.module.bar.controller.admin;

import co.yixiang.yshop.framework.security.core.service.SecurityFrameworkService;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTicketItemDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarTicketItemMapper;
import co.yixiang.yshop.module.bar.service.BarAccess;
import co.yixiang.yshop.module.bar.service.BarShopService;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BarTicketItemsControllerTest extends BaseDbUnitTest {

    private static final Long SHOP = 1001L;
    private static final Long OTHER_SHOP = 1002L;
    private static final Long ADMIN = 9001L;

    @jakarta.annotation.Resource
    private BarTicketItemMapper ticketItemMapper;

    @Test
    void listsOnlyEnabledItemsFromRequestedShopAndOrmHidesDeletedRows() throws Exception {
        insertTicket(91001L, SHOP, "可用券", 0, false);
        insertTicket(91002L, SHOP, "停用券", 1, false);
        insertTicket(91003L, OTHER_SHOP, "其他门店券", 0, false);
        insertTicket(91004L, SHOP, "已删除券", 0, true);

        var security = mock(SecurityFrameworkService.class);
        when(security.hasPermission("bar:asset:read")).thenReturn(true);
        var access = new BarAccess(security);
        access.setAdminShops(Map.of(ADMIN, Set.of(SHOP)));
        var shops = mock(BarShopService.class);
        var controller = controller(access, shops);

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            var response = controller.ticketItems(SHOP);

            assertTrue(response.isSuccess());
            assertEquals(List.of(new BarAdminController.TicketItemOptionVO(91001L, "可用券")), response.getData());
            verify(shops).requireShop(SHOP);
        }
    }

    @Test
    void requiresReadPermissionAndShopScopeAndDeclaresMethodSecurity() throws Exception {
        var method = BarAdminController.class.getMethod("ticketItems", Long.class);
        assertEquals("@ss.hasPermission('bar:asset:read')", method.getAnnotation(PreAuthorize.class).value());

        var security = mock(SecurityFrameworkService.class);
        var access = new BarAccess(security);
        access.setAdminShops(Map.of(ADMIN, Set.of(SHOP)));
        var shops = mock(BarShopService.class);
        var controller = controller(access, shops);

        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(ADMIN);
            when(security.hasPermission("bar:asset:read")).thenReturn(false);
            assertThrows(RuntimeException.class, () -> controller.ticketItems(SHOP));
            verify(shops, never()).requireShop(any());

            when(security.hasPermission("bar:asset:read")).thenReturn(true);
            assertThrows(RuntimeException.class, () -> controller.ticketItems(OTHER_SHOP));
            verify(shops, never()).requireShop(OTHER_SHOP);

            doThrow(new IllegalStateException("shop is not active")).when(shops).requireShop(SHOP);
            assertThrows(IllegalStateException.class, () -> controller.ticketItems(SHOP));
        }
    }

    private void insertTicket(Long id, Long shopId, String name, Integer status, boolean deleted) {
        var ticket = new BarTicketItemDO();
        ticket.setId(id);
        ticket.setShopId(shopId);
        ticket.setName(name);
        ticket.setDenomFen(1000);
        ticket.setStatus(status);
        ticket.setDeleted(deleted);
        ticketItemMapper.insert(ticket);
    }

    private BarAdminController controller(BarAccess access, BarShopService shops) throws Exception {
        var constructor = BarAdminController.class.getConstructors()[0];
        List<Object> args = new ArrayList<>();
        for (Class<?> type : constructor.getParameterTypes()) {
            if (type == BarAccess.class) args.add(access);
            else if (type == BarShopService.class) args.add(shops);
            else if (type == BarTicketItemMapper.class) args.add(ticketItemMapper);
            else args.add(mock(type));
        }
        return (BarAdminController) constructor.newInstance(args.toArray());
    }
}
