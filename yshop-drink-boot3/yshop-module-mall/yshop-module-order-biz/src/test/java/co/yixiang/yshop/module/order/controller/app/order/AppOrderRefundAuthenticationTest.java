package co.yixiang.yshop.module.order.controller.app.order;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.aop.PreAuthenticatedAspect;
import co.yixiang.yshop.module.order.controller.app.order.param.AppRefundParam;
import co.yixiang.yshop.module.order.dal.redis.order.AsyncOrderRedisDAO;
import co.yixiang.yshop.module.order.service.storeorder.AppStoreOrderService;
import co.yixiang.yshop.module.order.service.storeorder.AppStoreOrderServiceImpl;
import co.yixiang.yshop.module.order.service.storeorder.WechatV3OrderPaymentService;
import co.yixiang.yshop.module.store.service.storeshop.AppStoreShopService;
import com.egzosn.pay.spring.boot.core.PayServiceManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class AppOrderRefundAuthenticationTest {
    @AfterEach
    void clearIdentity() { SecurityContextHolder.clearContext(); }

    private AppOrderController proxy(AppStoreOrderService service) {
        AppOrderController controller = new AppOrderController(service, mock(WechatV3OrderPaymentService.class), mock(AsyncOrderRedisDAO.class),
                mock(PayServiceManager.class), mock(AppStoreShopService.class));
        AspectJProxyFactory factory = new AspectJProxyFactory(controller);
        factory.setProxyTargetClass(true);
        factory.addAspect(new PreAuthenticatedAspect());
        return factory.getProxy();
    }

    private AppRefundParam request() {
        AppRefundParam request = new AppRefundParam();
        request.setUni("owned-order"); request.setText("test refund reason");
        return request;
    }

    @Test
    void anonymousRefundCannotReachServiceThroughTheRealAuthenticationAspect() {
        SecurityContextHolder.clearContext();
        AppStoreOrderService service = mock(AppStoreOrderService.class);
        ServiceException failure = assertThrows(ServiceException.class, () -> proxy(service).refundVerify(request()));
        assertEquals(401, failure.getCode());
        verifyNoInteractions(service);
    }

    @Test
    void authenticatedRefundUsesServerIdentity() {
        AppStoreOrderService service = mock(AppStoreOrderService.class);
        LoginUser user = new LoginUser(); user.setId(7L);
        SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
        proxy(service).refundVerify(request());
        verify(service).orderApplyRefund(null, null, "test refund reason", "owned-order", 7L);
    }

    @Test
    void serviceRejectsMissingIdentityBeforeAnyUnscopedOrderLookup() {
        AppStoreOrderServiceImpl service = spy(new AppStoreOrderServiceImpl());
        assertThrows(ServiceException.class, () -> service.orderApplyRefund(null, null, "test", "owned-order", null));
        verify(service, never()).getOrderInfo(anyString(), any());
        verify(service, never()).updateById(any());
    }

    @Test
    void otherMemberCannotRequestRefundForTheOwnersOrder() {
        AppStoreOrderServiceImpl service = spy(new AppStoreOrderServiceImpl());
        doReturn(null).when(service).getOrderInfo("owned-order", 8L);
        assertThrows(ServiceException.class, () -> service.orderApplyRefund(null, null, "test", "owned-order", 8L));
        verify(service).getOrderInfo("owned-order", 8L);
        verify(service, never()).updateById(any());
    }
}
