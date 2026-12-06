package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.enums.OrderInfoEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest;
import co.yixiang.yshop.module.member.controller.app.user.vo.AppUserQueryVo;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.message.mq.producer.WeixinNoticeProducer;
import co.yixiang.yshop.module.order.controller.app.order.param.AppPayParam;
import co.yixiang.yshop.module.order.api.OrderDrinkCardPaymentApi;
import co.yixiang.yshop.module.order.controller.app.order.vo.AppStoreOrderQueryVo;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.enums.AppFromEnum;
import co.yixiang.yshop.module.order.enums.OrderLogEnum;
import co.yixiang.yshop.module.order.enums.PayTypeEnum;
import co.yixiang.yshop.module.order.mq.consumer.PayNoticeConsumer;
import co.yixiang.yshop.module.order.service.storeordercartinfo.StoreOrderCartInfoService;
import co.yixiang.yshop.module.order.service.storeorderstatus.StoreOrderStatusService;
import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import com.baomidou.mybatisplus.core.conditions.SharedString;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AppStoreOrderServicePaymentTest extends BaseMockitoUnitTest {

    @Mock
    private StoreOrderMapper storeOrderMapper;
    @Mock
    private MemberUserService userService;
    @Mock
    private UserBillService billService;
    @Mock
    private StoreOrderStatusService storeOrderStatusService;
    @Mock
    private StoreOrderCartInfoService storeOrderCartInfoService;
    @Mock
    private WeixinNoticeProducer weixinNoticeProducer;
    @Mock
    private ApplicationEventPublisher paymentEvents;
    @Mock
    private OrderDrinkCardPaymentApi drinkCardPaymentApi;

    private AppStoreOrderServiceImpl appStoreOrderService;

    @BeforeEach
    void setUp() {
        appStoreOrderService = spy(new AppStoreOrderServiceImpl());
        ReflectionTestUtils.setField(appStoreOrderService, "storeOrderMapper", storeOrderMapper);
        ReflectionTestUtils.setField(appStoreOrderService, "userService", userService);
        ReflectionTestUtils.setField(appStoreOrderService, "billService", billService);
        ReflectionTestUtils.setField(appStoreOrderService, "storeOrderStatusService", storeOrderStatusService);
        ReflectionTestUtils.setField(appStoreOrderService, "storeOrderCartInfoService", storeOrderCartInfoService);
        ReflectionTestUtils.setField(appStoreOrderService, "weixinNoticeProducer", weixinNoticeProducer);
        ReflectionTestUtils.setField(appStoreOrderService, "paymentEvents", paymentEvents);
        ReflectionTestUtils.setField(appStoreOrderService, "drinkCardPaymentApis", java.util.List.of(drinkCardPaymentApi));
    }

    @Test
    void yuePay_locksPendingOrderBeforeDebitingAndCallsPaySuccess() {
        String orderId = "order-yue-1";
        Long uid = 7L;
        BigDecimal amount = new BigDecimal("12.50");
        StoreOrderDO pendingOrder = order(orderId, uid, OrderInfoEnum.PAY_STATUS_0.getValue());
        pendingOrder.setPayPrice(amount);
        AppUserQueryVo userInfo = new AppUserQueryVo();
        userInfo.setNowMoney(new BigDecimal("20.00"));

        when(storeOrderMapper.selectOne(any())).thenReturn(pendingOrder);
        when(userService.getAppUser(uid)).thenReturn(userInfo);
        doNothing().when(appStoreOrderService).paySuccess(orderId, PayTypeEnum.YUE.getValue());

        appStoreOrderService.yuePay(orderId, uid);

        ArgumentCaptor<Wrapper<StoreOrderDO>> lockQuery = ArgumentCaptor.forClass(Wrapper.class);
        InOrder inOrder = org.mockito.Mockito.inOrder(storeOrderMapper, userService, appStoreOrderService);
        inOrder.verify(storeOrderMapper).selectOne(lockQuery.capture());
        inOrder.verify(userService).getAppUser(uid);
        inOrder.verify(userService).decPrice(uid, amount);
        inOrder.verify(appStoreOrderService).paySuccess(orderId, PayTypeEnum.YUE.getValue());
        SharedString lastSql = (SharedString) ReflectionTestUtils.getField(lockQuery.getValue(), "lastSql");
        assertEquals("FOR UPDATE", lastSql.getStringValue().trim());
    }

    @Test
    void yuePay_rejectsAlreadyPaidOrderWithoutDebitingAgain() {
        String orderId = "order-yue-paid";
        Long uid = 8L;
        when(storeOrderMapper.selectOne(any())).thenReturn(
                order(orderId, uid, OrderInfoEnum.PAY_STATUS_1.getValue()));

        assertThrows(ServiceException.class, () -> appStoreOrderService.yuePay(orderId, uid));

        verify(userService, never()).decPrice(any(), any());
        verify(appStoreOrderService, never()).paySuccess(any(), any());
    }

    @Test
    void pay_rejectsConfirmedAmountThatDiffersFromLockedOrderBeforeCallingProvider() {
        StoreOrderDO pending = order("order-amount-mismatch", 12L, OrderInfoEnum.PAY_STATUS_0.getValue());
        pending.setPayPrice(new BigDecimal("12.50"));
        when(storeOrderMapper.selectOne(any())).thenReturn(pending);
        AppPayParam param = payment("order-amount-mismatch", "weixin", new BigDecimal("12.51"));

        assertThrows(ServiceException.class, () -> appStoreOrderService.pay(12L, param));

        verify(userService, never()).getUser(any());
        verify(billService, never()).getOne(any());
    }

    @Test
    void drinkCardPayRequiresExactTenthsThenConsumesBeforeMarkingPaidAndCreatesNoRmbBill() {
        String orderId = "1234567890123456789";
        Long uid = 18L;
        StoreOrderDO pending = drinkCardOrder(orderId, uid, 0, 3L);
        when(storeOrderMapper.selectOne(any())).thenReturn(pending, pending, pending);
        doReturn(orderInfo(orderId, uid, 81L, BigDecimal.ZERO, 0))
                .when(appStoreOrderService).getOrderInfo(orderId, null);
        when(billService.getOne(any())).thenReturn(null);
        when(userService.getUser(uid)).thenReturn(member(uid));
        doReturn(true).when(appStoreOrderService).update(any(StoreOrderDO.class), any(Wrapper.class));

        AppPayParam param = payment(orderId, "drink_card", BigDecimal.ZERO);
        param.setConfirmedDrinkCardTenths(3L);
        assertEquals(java.util.Map.of("status", "ok"), appStoreOrderService.pay(uid, param));

        InOrder order = org.mockito.Mockito.inOrder(drinkCardPaymentApi, appStoreOrderService);
        order.verify(drinkCardPaymentApi).consume(12L, 1001L, uid, 3L, orderId);
        order.verify(appStoreOrderService).update(any(StoreOrderDO.class), any(Wrapper.class));
        verify(billService, never()).expend(any(), any(), any(), any(), anyDouble(), anyDouble(), any());
        verify(userService).incPayCount(uid);
        ArgumentCaptor<PayNoticeMessage> event = ArgumentCaptor.forClass(PayNoticeMessage.class);
        verify(paymentEvents).publishEvent(event.capture());
        assertEquals("drink_card", event.getValue().getPayType());
    }

    @Test
    void drinkCardPayWithNullMemberLoginTypeCompletesWithoutWechatSubscriptionNotice() {
        String orderId = "1234567890123456786";
        Long uid = 21L;
        StoreOrderDO pending = drinkCardOrder(orderId, uid, 0, 3L);
        when(storeOrderMapper.selectOne(any())).thenReturn(pending, pending, pending);
        AppStoreOrderQueryVo orderInfo = orderInfo(orderId, uid, 82L, BigDecimal.ZERO, 0);
        orderInfo.setOrderType(OrderLogEnum.ORDER_TAKE_IN.getValue());
        doReturn(orderInfo).when(appStoreOrderService).getOrderInfo(orderId, null);
        when(billService.getOne(any())).thenReturn(null);
        MemberUserDO userInfo = member(uid);
        userInfo.setLoginType(null);
        when(userService.getUser(uid)).thenReturn(userInfo);
        doReturn(true).when(appStoreOrderService).update(any(StoreOrderDO.class), any(Wrapper.class));

        AppPayParam param = payment(orderId, "drink_card", BigDecimal.ZERO);
        param.setConfirmedDrinkCardTenths(3L);
        assertEquals(java.util.Map.of("status", "ok"), appStoreOrderService.pay(uid, param));

        verify(userService).incPayCount(uid);
        verify(billService, never()).expend(any(), any(), any(), any(), anyDouble(), anyDouble(), any());
        org.mockito.Mockito.verifyNoInteractions(weixinNoticeProducer);
        verify(paymentEvents).publishEvent(any(PayNoticeMessage.class));
    }

    @Test
    void drinkCardPayRejectsWrongConfirmationAndLegacySuccessPathsCannotPayCardOrder() {
        String orderId = "1234567890123456788";
        StoreOrderDO pending = drinkCardOrder(orderId, 19L, 0, 3L);
        when(storeOrderMapper.selectOne(any())).thenReturn(pending, pending);
        AppPayParam wrong = payment(orderId, "drink_card", BigDecimal.ZERO);
        wrong.setConfirmedDrinkCardTenths(4L);

        assertThrows(ServiceException.class, () -> appStoreOrderService.pay(19L, wrong));
        verify(drinkCardPaymentApi, never()).consume(any(), any(), anyLong(), anyLong(), any());

        assertThrows(ServiceException.class, () -> appStoreOrderService.paySuccess(orderId, "cash"));
        assertThrows(ServiceException.class, () -> appStoreOrderService.paySuccess(orderId, "weixin"));
        verify(drinkCardPaymentApi, never()).consume(any(), any(), anyLong(), anyLong(), any());
        verify(billService, never()).getOne(any());
        verify(userService, never()).decPrice(any(), any());
    }

    @Test
    void drinkCardRefundRequestIsRejectedBeforeChangingRefundState() {
        Long uid = 24L;
        AppStoreOrderQueryVo order = new AppStoreOrderQueryVo();
        order.setPayAsset("DRINK_CARD");
        order.setRefundStatus(0);
        doReturn(order).when(appStoreOrderService).getOrderInfo("card-refund", uid);

        assertThrows(ServiceException.class, () -> appStoreOrderService.orderApplyRefund(
                "reason", "", "text", "card-refund", uid));

        verify(appStoreOrderService, never()).updateById(any(StoreOrderDO.class));
        org.mockito.Mockito.verifyNoInteractions(storeOrderStatusService);
    }

    @Test
    void repeatedCardConfirmationReturnsPriorResultWithoutDebitingAgain() {
        StoreOrderDO paid = drinkCardOrder("1234567890123456787", 20L,
                OrderInfoEnum.PAY_STATUS_1.getValue(), 3L);
        paid.setPayType(PayTypeEnum.DRINK_CARD.getValue());
        when(storeOrderMapper.selectOne(any())).thenReturn(paid);
        AppPayParam param = payment(paid.getOrderId(), "drink_card", BigDecimal.ZERO);
        param.setConfirmedDrinkCardTenths(3L);

        assertEquals(java.util.Map.of("status", "ok"), appStoreOrderService.pay(20L, param));
        verify(drinkCardPaymentApi, never()).consume(any(), any(), anyLong(), anyLong(), any());
    }

    @Test
    void pay_rejectsRefundedCancelledAndSystemDeletedOrdersBeforeCharging() {
        StoreOrderDO refundRequested = order("order-refund", 13L, 0);
        refundRequested.setPayPrice(new BigDecimal("5.00"));
        refundRequested.setStatus(-1);
        StoreOrderDO refundPending = order("order-refund-pending", 13L, 0);
        refundPending.setPayPrice(new BigDecimal("5.00"));
        refundPending.setRefundStatus(1);
        StoreOrderDO systemDeleted = order("order-deleted", 13L, 0);
        systemDeleted.setPayPrice(new BigDecimal("5.00"));
        systemDeleted.setIsSystemDel(1);
        when(storeOrderMapper.selectOne(any())).thenReturn(refundRequested, refundPending, systemDeleted);
        AppPayParam param = payment("order-refund", "weixin", new BigDecimal("5.00"));

        assertThrows(ServiceException.class, () -> appStoreOrderService.pay(13L, param));
        param.setUni("order-refund-pending");
        assertThrows(ServiceException.class, () -> appStoreOrderService.pay(13L, param));
        param.setUni("order-deleted");
        assertThrows(ServiceException.class, () -> appStoreOrderService.pay(13L, param));

        verify(userService, never()).getUser(any());
    }

    @Test
    void pay_rejectsMissingOrNegativePersistedAmount() {
        StoreOrderDO missing = order("order-no-amount", 14L, 0);
        StoreOrderDO negative = order("order-negative-amount", 14L, 0);
        negative.setPayPrice(new BigDecimal("-0.01"));
        when(storeOrderMapper.selectOne(any())).thenReturn(missing, negative);
        AppPayParam param = payment("order-no-amount", "weixin", null);

        assertThrows(ServiceException.class, () -> appStoreOrderService.pay(14L, param));
        param.setUni("order-negative-amount");
        assertThrows(ServiceException.class, () -> appStoreOrderService.pay(14L, param));

        verify(userService, never()).getUser(any());
    }

    @Test
    void payRejectsOrderReturnedForAnotherMember() {
        StoreOrderDO foreignOrder = order("foreign-order", 99L, 0);
        foreignOrder.setPayPrice(new BigDecimal("8.00"));
        when(storeOrderMapper.selectOne(any())).thenReturn(foreignOrder);

        assertThrows(ServiceException.class,
                () -> appStoreOrderService.pay(15L, payment("foreign-order", "weixin", new BigDecimal("8.00"))));

        verify(userService, never()).getUser(any());
    }

    @Test
    void directServiceRejectsMiniProgramSourceInsteadOfFallingBackToLegacyJsapi() {
        AppPayParam param = payment("miniapp-direct-call", "weixin", BigDecimal.TEN);
        param.setFrom("routine");

        assertThrows(ServiceException.class, () -> appStoreOrderService.pay(15L, param));

        org.mockito.Mockito.verifyNoInteractions(storeOrderMapper, userService, billService, paymentEvents);
    }

    @Test
    void pay_doesNotTurnUnimplementedBillIntoZeroAmountOrder() {
        when(storeOrderMapper.selectOne(any())).thenReturn(null);

        assertThrows(ServiceException.class,
                () -> appStoreOrderService.pay(15L, payment("bill-only", "weixin", BigDecimal.ZERO)));

        verify(billService, never()).getOne(any());
        verify(userService, never()).getUser(any());
    }

    @Test
    void payUsesLockedDatabaseAmountForBalanceDebit() {
        BigDecimal amount = new BigDecimal("16.80");
        StoreOrderDO pending = order("order-yue-confirmed", 16L, 0);
        pending.setUnique("legacy-alias");
        pending.setPayPrice(amount);
        when(storeOrderMapper.selectOne(any())).thenReturn(pending);
        when(userService.getUser(16L)).thenReturn(member(16L));
        AppUserQueryVo balance = new AppUserQueryVo();
        balance.setNowMoney(new BigDecimal("20.00"));
        when(userService.getAppUser(16L)).thenReturn(balance);
        doNothing().when(appStoreOrderService).paySuccess("order-yue-confirmed", PayTypeEnum.YUE.getValue());

        appStoreOrderService.pay(16L, payment("legacy-alias", "yue", new BigDecimal("16.80")));

        verify(userService).decPrice(16L, amount);
        verify(appStoreOrderService).paySuccess("order-yue-confirmed", PayTypeEnum.YUE.getValue());
    }

    @Test
    void cashEntry_delegatesToSharedPaySuccess() {
        Long id = 31L;
        String orderId = "order-cash-1";
        StoreOrderServiceImpl cashService = new StoreOrderServiceImpl();
        ReflectionTestUtils.setField(cashService, "storeOrderMapper", storeOrderMapper);
        AppStoreOrderService sharedService = org.mockito.Mockito.mock(AppStoreOrderService.class);
        ReflectionTestUtils.setField(cashService, "appStoreOrderService", sharedService);
        when(storeOrderMapper.selectById(id)).thenReturn(order(orderId, 9L,
                OrderInfoEnum.PAY_STATUS_0.getValue()));

        cashService.payStoreOrder(id);

        verify(sharedService).paySuccess(orderId, PayTypeEnum.CASH.getValue());
    }

    @Test
    void adminOfflinePaymentCannotMarkWechatV3OrDrinkCardOrdersPaid() {
        StoreOrderDO v3Order = order("order-v3-offline", 9L, OrderInfoEnum.PAY_STATUS_0.getValue());
        v3Order.setOutTradeNo("WV3:synthetic-trade");
        StoreOrderDO drinkCardOrder = drinkCardOrder("order-card-offline", 10L,
                OrderInfoEnum.PAY_STATUS_0.getValue(), 3L);
        when(storeOrderMapper.selectById(31L)).thenReturn(v3Order, v3Order);
        when(storeOrderMapper.selectById(32L)).thenReturn(drinkCardOrder, drinkCardOrder);
        when(storeOrderMapper.selectOne(any())).thenReturn(v3Order, drinkCardOrder);

        AppStoreOrderServiceImpl sharedService = new AppStoreOrderServiceImpl();
        ReflectionTestUtils.setField(sharedService, "storeOrderMapper", storeOrderMapper);
        StoreOrderServiceImpl adminService = new StoreOrderServiceImpl();
        ReflectionTestUtils.setField(adminService, "storeOrderMapper", storeOrderMapper);
        ReflectionTestUtils.setField(adminService, "appStoreOrderService", sharedService);

        assertThrows(ServiceException.class, () -> adminService.payStoreOrder(31L));
        assertThrows(ServiceException.class, () -> adminService.payStoreOrder(32L));

        verify(storeOrderMapper, never()).update(any(), any());
        verify(billService, never()).getOne(any());
        verify(userService, never()).incPayCount(any());
    }

    @Test
    void payNoticeConsumer_delegatesToVerifiedReceiptEntry() {
        AppStoreOrderService sharedService = org.mockito.Mockito.mock(AppStoreOrderService.class);
        PayNoticeConsumer consumer = new PayNoticeConsumer();
        ReflectionTestUtils.setField(consumer, "appStoreOrderService", sharedService);
        PayNoticeMessage message = new PayNoticeMessage();
        message.setOrderId("order-notice-1");
        message.setPayType(PayTypeEnum.WEIXIN.getValue());

        consumer.onMessage(message);

        verify(sharedService).paySuccessNotice(message);
    }

    @Test
    void paySuccess_firstPaymentUpdatesOrderAndPublishesNoticeOnce() {
        String orderId = "order-success-1";
        Long uid = 10L;
        BigDecimal amount = new BigDecimal("18.00");
        StoreOrderDO pendingOrder = order(orderId, uid, OrderInfoEnum.PAY_STATUS_0.getValue());
        pendingOrder.setPayPrice(amount);
        AppStoreOrderQueryVo orderInfo = orderInfo(orderId, uid, 41L, amount,
                OrderInfoEnum.PAY_STATUS_0.getValue());
        MemberUserDO userInfo = member(uid);
        when(billService.getOne(any())).thenReturn(null);
        when(storeOrderMapper.selectOne(any())).thenReturn(pendingOrder);
        doReturn(orderInfo).when(appStoreOrderService).getOrderInfo(orderId, null);
        when(userService.getUser(uid)).thenReturn(userInfo);
        doReturn(true).when(appStoreOrderService).update(any(StoreOrderDO.class), any(Wrapper.class));

        appStoreOrderService.paySuccess(orderId, PayTypeEnum.CASH.getValue());

        ArgumentCaptor<StoreOrderDO> update = ArgumentCaptor.forClass(StoreOrderDO.class);
        verify(appStoreOrderService).update(update.capture(), any(Wrapper.class));
        assertEquals(OrderInfoEnum.PAY_STATUS_1.getValue(), update.getValue().getPaid());
        assertEquals(PayTypeEnum.CASH.getValue(), update.getValue().getPayType());
        verify(userService).incPayCount(uid);
        verify(billService).expend(uid, "购买商品", "now_money", "pay_product",
                amount.doubleValue(), userInfo.getNowMoney().doubleValue(), "现金支付" + amount + "元购买商品");
        verify(storeOrderStatusService).create(uid, orderInfo.getId(),
                OrderLogEnum.PAY_ORDER_SUCCESS.getValue(), OrderLogEnum.PAY_ORDER_SUCCESS.getDesc());
        ArgumentCaptor<PayNoticeMessage> event = ArgumentCaptor.forClass(PayNoticeMessage.class);
        verify(paymentEvents).publishEvent(event.capture());
        assertEquals(orderId, event.getValue().getOrderId());
        assertEquals(PayTypeEnum.CASH.getValue(), event.getValue().getPayType());
    }

    @Test
    void paySuccess_duplicatePaymentPublishesNoticeWithoutRepeatingSideEffects() {
        String orderId = "order-success-paid";
        Long uid = 11L;
        StoreOrderDO paidOrder = order(orderId, uid, OrderInfoEnum.PAY_STATUS_1.getValue());
        paidOrder.setPayPrice(new BigDecimal("9.00"));
        paidOrder.setPayType("weixin");
        AppStoreOrderQueryVo orderInfo = orderInfo(orderId, uid, 42L, new BigDecimal("9.00"),
                OrderInfoEnum.PAY_STATUS_1.getValue());
        when(billService.getOne(any())).thenReturn(null);
        when(storeOrderMapper.selectOne(any())).thenReturn(paidOrder);
        doReturn(orderInfo).when(appStoreOrderService).getOrderInfo(orderId, null);

        appStoreOrderService.paySuccessNotice(receipt(orderId, 900L));
        appStoreOrderService.paySuccessNotice(receipt(orderId, 900L));

        verify(appStoreOrderService, never()).update(any(StoreOrderDO.class), any(Wrapper.class));
        verify(userService, never()).incPayCount(any());
        verify(billService, never()).expend(any(), any(), any(), any(), anyDouble(), anyDouble(), any());
        verify(storeOrderStatusService, never()).create(any(), any(), any(), any());
        ArgumentCaptor<PayNoticeMessage> events = ArgumentCaptor.forClass(PayNoticeMessage.class);
        verify(paymentEvents, times(2)).publishEvent(events.capture());
        assertEquals(2, events.getAllValues().size());
        assertEquals(orderId, events.getAllValues().get(0).getOrderId());
        assertEquals(orderId, events.getAllValues().get(1).getOrderId());
    }

    @Test
    void failedPaidStateWriteDoesNotCreateBillsOrPublishSuccess() {
        StoreOrderDO pending = order("order-update-failed", 7L, 0);
        pending.setPayPrice(BigDecimal.TEN);
        pending.setPayType("weixin");
        when(billService.getOne(any())).thenReturn(null);
        when(storeOrderMapper.selectOne(any())).thenReturn(pending);
        doReturn(orderInfo("order-update-failed", 7L, 71L, BigDecimal.TEN, 0))
                .when(appStoreOrderService).getOrderInfo("order-update-failed", null);
        doReturn(false).when(appStoreOrderService).update(any(StoreOrderDO.class), any(Wrapper.class));
        assertThrows(ServiceException.class, () -> appStoreOrderService.paySuccessNotice(receipt("order-update-failed", 1000L)));
        org.mockito.Mockito.verifyNoInteractions(userService, storeOrderStatusService, paymentEvents);
        verify(billService, never()).expend(any(), any(), any(), any(), anyDouble(), anyDouble(), any());
    }

    private static PayNoticeMessage receipt(String orderId, Long amountFen) {
        PayNoticeMessage notice = new PayNoticeMessage();
        notice.setOrderId(orderId); notice.setPayType("weixin");
        notice.setPaidAmountFen(amountFen); notice.setCurrency("CNY");
        notice.setTransactionId("synthetic-transaction");
        notice.setMerchantId("synthetic-merchant"); notice.setAppId("synthetic-app");
        return notice;
    }

    @Test
    void switchingExternalChannelPersistsItBeforeRequestingGateway() {
        StoreOrderDO row = order("channel-change", 7L, 0);
        row.setPayPrice(BigDecimal.TEN); row.setPayType("alipay");
        when(storeOrderMapper.selectOne(any())).thenReturn(row);
        when(userService.getUser(7L)).thenReturn(member(7L));
        var gateway = org.mockito.Mockito.mock(com.egzosn.pay.spring.boot.core.PayServiceManager.class);
        ReflectionTestUtils.setField(appStoreOrderService, "manager", gateway);
        when(gateway.getOrderInfo(any(com.egzosn.pay.spring.boot.core.bean.MerchantPayOrder.class)))
                .thenReturn(java.util.Map.of());
        doReturn(true).when(appStoreOrderService).update(any(StoreOrderDO.class), any(Wrapper.class));
        appStoreOrderService.pay(7L, payment("channel-change", "weixin", BigDecimal.TEN));
        var sequence = org.mockito.Mockito.inOrder(appStoreOrderService, gateway);
        var update = ArgumentCaptor.forClass(StoreOrderDO.class);
        sequence.verify(appStoreOrderService).update(update.capture(), any(Wrapper.class));
        assertEquals("weixin", update.getValue().getPayType());
        sequence.verify(gateway).getOrderInfo(any(com.egzosn.pay.spring.boot.core.bean.MerchantPayOrder.class));
    }

    @Test
    void failedChannelPersistenceNeverStartsAGatewayPayment() {
        StoreOrderDO row = order("channel-failure", 7L, 0);
        row.setPayPrice(BigDecimal.TEN); row.setPayType("alipay");
        when(storeOrderMapper.selectOne(any())).thenReturn(row);
        var gateway = org.mockito.Mockito.mock(com.egzosn.pay.spring.boot.core.PayServiceManager.class);
        ReflectionTestUtils.setField(appStoreOrderService, "manager", gateway);
        doReturn(false).when(appStoreOrderService).update(any(StoreOrderDO.class), any(Wrapper.class));
        assertThrows(ServiceException.class, () -> appStoreOrderService.pay(7L, payment("channel-failure", "weixin", BigDecimal.TEN)));
        org.mockito.Mockito.verifyNoInteractions(gateway, userService);
    }

    @Test
    void externalReceiptMustMatchFrozenAmountBeforeAnySideEffects() {
        StoreOrderDO row = order("receipt-amount", 7L, 0);
        row.setPayPrice(new BigDecimal("10.00")); row.setPayType("weixin");
        when(storeOrderMapper.selectOne(any())).thenReturn(row);
        when(billService.getOne(any())).thenReturn(null);
        for (long amount : new long[]{999L, 1001L, 0L}) {
            assertThrows(ServiceException.class, () ->
                    appStoreOrderService.paySuccessNotice(receipt("receipt-amount", amount)));
        }
        verify(appStoreOrderService, never()).update(any(StoreOrderDO.class), any(Wrapper.class));
        org.mockito.Mockito.verifyNoInteractions(userService, storeOrderStatusService, paymentEvents);
    }

    @Test
    void invalidOrLegacyReceiptsAndDirectExternalSuccessAreRejected() {
        for (String type : new String[]{"weixin", "alipay", "unknown", "drink_card"}) {
            assertThrows(ServiceException.class, () -> appStoreOrderService.paySuccess("receipt", type));
        }
        assertThrows(ServiceException.class, () -> appStoreOrderService.paySuccessNotice(null));
        PayNoticeMessage legacy = new PayNoticeMessage(); legacy.setOrderId("receipt"); legacy.setPayType("weixin");
        assertThrows(ServiceException.class, () -> appStoreOrderService.paySuccessNotice(legacy));
        for (int kind = 0; kind < 8; kind++) {
            PayNoticeMessage invalid = receipt("receipt", 1000L);
            switch (kind) {
                case 0 -> invalid.setPaidAmountFen(-1L);
                case 1 -> invalid.setCurrency("USD");
                case 2 -> invalid.setTransactionId(" ");
                case 3 -> invalid.setMerchantId(null);
                case 4 -> invalid.setAppId("");
                case 5 -> invalid.setPayType("cash");
                case 6 -> invalid.setOrderId("");
                case 7 -> invalid.setPaidAmountFen(0L);
            }
            assertThrows(ServiceException.class, () -> appStoreOrderService.paySuccessNotice(invalid));
        }
        org.mockito.Mockito.verifyNoInteractions(storeOrderMapper, billService, userService, paymentEvents);
    }

    @Test
    void externalReceiptRejectsWrongChannelAndFractionalServerAmount() {
        StoreOrderDO row = order("receipt-channel", 7L, 0);
        row.setPayPrice(BigDecimal.TEN); row.setPayType("alipay");
        when(storeOrderMapper.selectOne(any())).thenReturn(row);
        when(billService.getOne(any())).thenReturn(null);
        assertThrows(ServiceException.class, () -> appStoreOrderService.paySuccessNotice(receipt("receipt-channel", 1000L)));
        row.setPayType("weixin"); row.setPayPrice(new BigDecimal("10.001"));
        assertThrows(ServiceException.class, () -> appStoreOrderService.paySuccessNotice(receipt("receipt-channel", 1000L)));
        org.mockito.Mockito.verifyNoInteractions(userService, storeOrderStatusService, paymentEvents);
    }

    @Test
    void exactExternalReceiptUpdatesOnceAndMismatchStillRejectedAfterPaid() {
        StoreOrderDO row = order("receipt-exact", 7L, 0);
        row.setPayPrice(BigDecimal.TEN); row.setPayType("weixin");
        when(storeOrderMapper.selectOne(any())).thenReturn(row);
        when(billService.getOne(any())).thenReturn(null);
        doReturn(orderInfo("receipt-exact", 7L, 72L, BigDecimal.TEN, 0))
                .when(appStoreOrderService).getOrderInfo("receipt-exact", null);
        when(userService.getUser(7L)).thenReturn(member(7L));
        doReturn(true).when(appStoreOrderService).update(any(StoreOrderDO.class), any(Wrapper.class));
        appStoreOrderService.paySuccessNotice(receipt("receipt-exact", 1000L));
        row.setPaid(1);
        appStoreOrderService.paySuccessNotice(receipt("receipt-exact", 1000L));
        assertThrows(ServiceException.class, () -> appStoreOrderService.paySuccessNotice(receipt("receipt-exact", 999L)));
        verify(appStoreOrderService, times(1)).update(any(StoreOrderDO.class), any(Wrapper.class));
        verify(userService, times(1)).incPayCount(7L);
        verify(paymentEvents, times(2)).publishEvent(any(PayNoticeMessage.class));
    }

    private static StoreOrderDO order(String orderId, Long uid, Integer paid) {
        StoreOrderDO order = new StoreOrderDO();
        order.setOrderId(orderId);
        order.setUid(uid);
        order.setPaid(paid);
        order.setStatus(OrderInfoEnum.STATUS_0.getValue());
        order.setRefundStatus(OrderInfoEnum.REFUND_STATUS_0.getValue());
        order.setIsSystemDel(0);
        return order;
    }

    private static AppPayParam payment(String unique, String payType, BigDecimal confirmedPrice) {
        AppPayParam param = new AppPayParam();
        param.setUni(unique);
        param.setPaytype(payType);
        param.setFrom(AppFromEnum.WECHAT.getValue());
        param.setConfirmedPayPrice(confirmedPrice);
        return param;
    }

    private static StoreOrderDO drinkCardOrder(String orderId, Long uid, Integer paid, Long tenths) {
        StoreOrderDO order = order(orderId, uid, paid);
        order.setId(91L);
        order.setShopId(12L);
        order.setPayPrice(BigDecimal.ZERO);
        order.setPayAsset("DRINK_CARD");
        order.setDrinkCardTenthsPayable(tenths);
        order.setDrinkCardShopId(1001L);
        return order;
    }

    private static AppStoreOrderQueryVo orderInfo(String orderId, Long uid, Long id,
                                                   BigDecimal amount, Integer paid) {
        AppStoreOrderQueryVo orderInfo = new AppStoreOrderQueryVo();
        orderInfo.setOrderId(orderId);
        orderInfo.setUid(uid);
        orderInfo.setId(id);
        orderInfo.setPayPrice(amount);
        orderInfo.setPaid(paid);
        return orderInfo;
    }

    private static MemberUserDO member(Long uid) {
        MemberUserDO userInfo = new MemberUserDO();
        userInfo.setId(uid);
        userInfo.setNowMoney(new BigDecimal("50.00"));
        userInfo.setLoginType(AppFromEnum.H5.getValue());
        return userInfo;
    }
}
