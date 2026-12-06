package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest;
import co.yixiang.yshop.module.order.controller.admin.storeorder.vo.StoreOrderUpdateReqVO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StoreOrderPaymentFactsUpdateTest extends BaseMockitoUnitTest {

    private static final Long ORDER_ID = 71L;
    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 11, 2, 12, 30);

    @Mock
    private StoreOrderMapper storeOrderMapper;

    private StoreOrderServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new StoreOrderServiceImpl();
        ReflectionTestUtils.setField(service, "storeOrderMapper", storeOrderMapper);
    }

    @Test
    void rejectsChangedPaymentFactsForEveryOrdinaryOrderType() {
        String[] payAssets = {null, "CASH", "LEGACY", "DRINK_CARD"};
        for (String payAsset : payAssets) {
            assertPaymentFactChangeRejected(payAsset, request -> request.setPaid(1));
            assertPaymentFactChangeRejected(payAsset, request -> request.setPayType("alipay"));
            assertPaymentFactChangeRejected(payAsset, request -> request.setPayPrice(new BigDecimal("9.00")));
            assertPaymentFactChangeRejected(payAsset, request -> request.setPayTime(PAID_AT.plusSeconds(1)));
        }

        verify(storeOrderMapper, never()).updateById(any(StoreOrderDO.class));
    }

    @Test
    void acceptsRedundantMatchingFactsButNeverWritesThemBackDuringOrdinaryUpdate() {
        StoreOrderDO current = order("CASH");
        current.setPaid(1);
        current.setPayType("weixin");
        current.setPayPrice(new BigDecimal("10.00"));
        current.setPayTime(PAID_AT);
        when(storeOrderMapper.selectById(ORDER_ID)).thenReturn(current);

        StoreOrderUpdateReqVO request = new StoreOrderUpdateReqVO();
        request.setId(ORDER_ID);
        request.setUpdateType("修改订单");
        request.setRemark("updated by staff");
        request.setPaid(1);
        request.setPayType("weixin");
        request.setPayPrice(new BigDecimal("10.00"));
        request.setPayTime(PAID_AT);

        service.updateStoreOrder(request);

        ArgumentCaptor<StoreOrderDO> update = ArgumentCaptor.forClass(StoreOrderDO.class);
        verify(storeOrderMapper).updateById(update.capture());
        assertEquals("updated by staff", update.getValue().getRemark());
        assertNull(update.getValue().getPaid());
        assertNull(update.getValue().getPayType());
        assertNull(update.getValue().getPayPrice());
        assertNull(update.getValue().getPayTime());
    }

    private void assertPaymentFactChangeRejected(String payAsset,
                                                 java.util.function.Consumer<StoreOrderUpdateReqVO> change) {
        when(storeOrderMapper.selectById(ORDER_ID)).thenReturn(order(payAsset));
        StoreOrderUpdateReqVO request = new StoreOrderUpdateReqVO();
        request.setId(ORDER_ID);
        request.setUpdateType("修改订单");
        change.accept(request);

        assertThrows(ServiceException.class, () -> service.updateStoreOrder(request),
                "payment fact change should be rejected for payAsset=" + payAsset);
    }

    private static StoreOrderDO order(String payAsset) {
        StoreOrderDO order = new StoreOrderDO();
        order.setId(ORDER_ID);
        order.setPaid(0);
        order.setPayType("weixin");
        order.setPayPrice(new BigDecimal("10.00"));
        order.setPayTime(PAID_AT);
        order.setPayAsset(payAsset);
        order.setOutTradeNo("CASH".equals(payAsset) ? "WV3:synthetic-trade" : "legacy-trade");
        return order;
    }
}
