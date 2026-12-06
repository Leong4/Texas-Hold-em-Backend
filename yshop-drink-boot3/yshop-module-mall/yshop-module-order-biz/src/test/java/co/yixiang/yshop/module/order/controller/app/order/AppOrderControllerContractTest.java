package co.yixiang.yshop.module.order.controller.app.order;

import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.order.controller.app.order.vo.AppStoreOrderQueryVo;
import co.yixiang.yshop.module.order.service.storeorder.AppStoreOrderService;
import co.yixiang.yshop.module.order.service.storeorder.WechatV3OrderPaymentService;
import co.yixiang.yshop.module.order.dal.redis.order.AsyncOrderRedisDAO;
import co.yixiang.yshop.module.store.service.storeshop.AppStoreShopService;
import com.egzosn.pay.spring.boot.core.PayServiceManager;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class AppOrderControllerContractTest {

    @Test
    void detailMarksCurrentPaymentConfirmationContract() {
        AppStoreOrderService orderService = mock(AppStoreOrderService.class);
        AppOrderController controller = new AppOrderController(orderService, mock(WechatV3OrderPaymentService.class),
                mock(AsyncOrderRedisDAO.class), mock(PayServiceManager.class), mock(AppStoreShopService.class));
        AppStoreOrderQueryVo found = new AppStoreOrderQueryVo();
        AppStoreOrderQueryVo handled = new AppStoreOrderQueryVo();
        when(orderService.getOrderInfo("order-1", 42L)).thenReturn(found);
        when(orderService.handleOrder(found)).thenReturn(handled);

        try (MockedStatic<SecurityFrameworkUtils> auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(42L);
            var result = controller.detail("order-1");
            assertEquals(1, result.getData().getPaymentConfirmationVersion());
        }
    }
}
