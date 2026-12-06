package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.service.storeorder.WechatV3OrderRefundService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StoreOrderRefundSafetyTest extends BaseMockitoUnitTest {

    @Mock
    private StoreOrderMapper storeOrderMapper;
    @Mock
    private MemberUserService userService;
    @Mock
    private WechatV3OrderRefundService wechatV3Refunds;

    private StoreOrderServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new StoreOrderServiceImpl();
        ReflectionTestUtils.setField(service, "storeOrderMapper", storeOrderMapper);
        ReflectionTestUtils.setField(service, "userService", userService);
        ReflectionTestUtils.setField(service, "wechatV3OrderRefundService", wechatV3Refunds);
    }

    @Test
    void drinkCardAdminRefundRoutesToExactCardRefundWithoutCashMutation() {
        StoreOrderDO cardOrder = new StoreOrderDO();
        cardOrder.setId(7L);
        cardOrder.setOrderId("card-order-7");
        cardOrder.setPayAsset("DRINK_CARD");
        cardOrder.setPayPrice(BigDecimal.ZERO);
        cardOrder.setDrinkCardTenthsPayable(15L);
        when(storeOrderMapper.selectById(7L)).thenReturn(cardOrder);
        when(wechatV3Refunds.handles(cardOrder)).thenReturn(true);

        service.orderRefund(7L, BigDecimal.ZERO, 0, null);

        verify(wechatV3Refunds).requestFullRefund("card-order-7", BigDecimal.ZERO);
        verifyNoInteractions(userService);
        verify(storeOrderMapper, never()).updateById(any(StoreOrderDO.class));
    }
}
