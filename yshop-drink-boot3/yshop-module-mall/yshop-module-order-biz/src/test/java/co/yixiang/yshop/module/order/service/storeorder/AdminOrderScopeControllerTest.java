package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.order.controller.admin.storeorder.StoreOrderController;
import co.yixiang.yshop.module.order.controller.admin.storeorder.vo.StoreOrderRefundApplyVO;
import co.yixiang.yshop.module.order.controller.admin.storeorder.vo.*;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.enums.AdminShopScope;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.List;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AdminOrderScopeControllerTest {
    @Test void staffListIsMappedAndForeignSingleOrderWritesAreDeniedBeforeBusinessService() {
        var scope=mock(AdminShopScope.class);var service=mock(StoreOrderService.class);var mapper=mock(StoreOrderMapper.class);
        var controller=controller(scope,service,mapper);
        when(scope.allowedShops(9003L)).thenReturn(Set.of(1001L));
        when(scope.canManageShop(9003L,1001L)).thenReturn(true);
        when(scope.resolveMallShopId(1001L)).thenReturn(2L);
        try(var login=mockStatic(SecurityFrameworkUtils.class)) {
            login.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(9003L);
            var page=new StoreOrderPageReqVO();controller.getStoreOrderPage(page);
            assertEquals("2",page.getShopId());verify(service).getStoreOrderPage(page);
            var forged=new StoreOrderPageReqVO();forged.setShopId("3");
            assertThrows(RuntimeException.class,()->controller.getStoreOrderPage(forged));
            var foreign=new StoreOrderDO();foreign.setId(7L);foreign.setShopId(3L);
            when(mapper.selectOne(any())).thenReturn(foreign);clearInvocations(service);
            assertThrows(RuntimeException.class,()->controller.getStoreOrder(7L));
            assertThrows(RuntimeException.class,()->controller.deleteStoreOrder(7L));
            assertThrows(RuntimeException.class,()->controller.payStoreOrder(7L));
            assertThrows(RuntimeException.class,()->controller.takeStoreOrder(7L));
            assertThrows(RuntimeException.class,()->controller.getStoreOrderRecordList(7L));
            var refund=new StoreOrderRefundApplyVO();refund.setId(7L);refund.setRefundAmountFen(1L);refund.setRefundReason("x");
            assertThrows(RuntimeException.class,()->controller.refundApply(refund));
            verifyNoInteractions(service);
        }
    }

    @Test void ownOrderCannotBeMovedOrReassignedAndUnscopedStaffCannotList() {
        var scope=mock(AdminShopScope.class);var service=mock(StoreOrderService.class);var mapper=mock(StoreOrderMapper.class);
        var controller=controller(scope,service,mapper);
        when(scope.allowedShops(9003L)).thenReturn(Set.of(1001L));
        when(scope.canManageShop(9003L,1001L)).thenReturn(true);when(scope.resolveMallShopId(1001L)).thenReturn(2L);
        var own=new StoreOrderDO();own.setId(7L);own.setShopId(2L);own.setUid(91L);own.setOrderId("synthetic");
        when(mapper.selectOne(any())).thenReturn(own);
        try(var login=mockStatic(SecurityFrameworkUtils.class)) {
            login.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(9003L);
            var update=new StoreOrderUpdateReqVO();update.setId(7L);update.setShopId(3L);
            assertThrows(RuntimeException.class,()->controller.updateStoreOrder(update));
            update.setShopId(2L);update.setUid(92L);
            assertThrows(RuntimeException.class,()->controller.updateStoreOrder(update));
            verifyNoInteractions(service);
            update.setUid(91L);controller.updateStoreOrder(update);verify(service).updateStoreOrder(update);
            assertThrows(RuntimeException.class,()->controller.createStoreOrder(new StoreOrderCreateReqVO()));
            when(scope.allowedShops(9003L)).thenReturn(Set.of());
            assertThrows(RuntimeException.class,()->controller.getStoreOrderPage(new StoreOrderPageReqVO()));
        }
    }

    private StoreOrderController controller(AdminShopScope scope,StoreOrderService service,StoreOrderMapper mapper) {
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(new org.apache.ibatis.builder.MapperBuilderAssistant(
                new com.baomidou.mybatisplus.core.MybatisConfiguration(),"admin-order-scope"),StoreOrderDO.class);
        var controller=new StoreOrderController();
        ReflectionTestUtils.setField(controller,"adminShopScopes",List.of(scope));
        ReflectionTestUtils.setField(controller,"storeOrderService",service);
        ReflectionTestUtils.setField(controller,"scopeOrders",mapper);
        return controller;
    }
}
