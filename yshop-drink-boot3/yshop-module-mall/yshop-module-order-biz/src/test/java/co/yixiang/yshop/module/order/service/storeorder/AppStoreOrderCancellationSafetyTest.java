package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.order.controller.app.order.vo.AppStoreOrderQueryVo;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeordercartinfo.StoreOrderCartInfoDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderPaymentMapper;
import co.yixiang.yshop.module.order.service.storeordercartinfo.StoreOrderCartInfoService;
import co.yixiang.yshop.module.product.service.storeproduct.AppStoreProductService;
import com.baomidou.mybatisplus.core.conditions.SharedString;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AppStoreOrderCancellationSafetyTest extends BaseMockitoUnitTest {
    @Mock StoreOrderMapper mapper;
    @Mock WechatV3OrderPaymentMapper paymentMapper;
    @Mock PlatformTransactionManager transactionManager;
    @Mock StoreOrderCartInfoService lines;
    @Mock AppStoreProductService products;
    @Mock UserBillService bills;
    @Mock MemberUserService members;
    AppStoreOrderServiceImpl service;

    @BeforeEach
    void setUp() {
        service = spy(new AppStoreOrderServiceImpl());
        ReflectionTestUtils.setField(service, "storeOrderMapper", mapper);
        ReflectionTestUtils.setField(service, "wechatV3OrderPaymentMapper", paymentMapper);
        ReflectionTestUtils.setField(service, "transactionManager", transactionManager);
        ReflectionTestUtils.setField(service, "storeOrderCartInfoService", lines);
        ReflectionTestUtils.setField(service, "appStoreProductService", products);
        ReflectionTestUtils.setField(service, "billService", bills);
        ReflectionTestUtils.setField(service, "userService", members);
    }

    StoreOrderDO pending(int paid) {
        StoreOrderDO row = new StoreOrderDO(); row.setId(71L); row.setOrderId("order-71");
        row.setUid(7L); row.setPaid(paid); row.setStatus(0); row.setRefundStatus(0);
        row.setIsSystemDel(0); row.setPayPrice(BigDecimal.TEN);
        return row;
    }
    AppStoreOrderQueryVo view() {
        AppStoreOrderQueryVo view = new AppStoreOrderQueryVo();
        view.setId(71L); view.setOrderId("order-71"); view.setUid(7L); view.setPaid(0);
        view.setStatus(0); view.setRefundStatus(0); view.setCouponId(0);
        return view;
    }
    void inventory() {
        StoreOrderCartInfoDO line = new StoreOrderCartInfoDO();
        line.setProductId(5L); line.setNumber(2); line.setSpec("cup");
        when(lines.list(any(Wrapper.class))).thenReturn(List.of(line));
    }

    void enableTransactions() {
        when(transactionManager.getTransaction(any(TransactionDefinition.class))).thenReturn(new SimpleTransactionStatus());
    }

    @Test
    void cancellationLocksTheSameOrderBeforeRestoringStock() {
        enableTransactions();
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(pending(0));
        doReturn(view()).when(service).getOrderInfo("order-71", 7L);
        inventory(); when(mapper.markCancelled(71L)).thenReturn(1);
        service.cancelOrder("order-71", 7L);
        ArgumentCaptor<Wrapper<StoreOrderDO>> query = ArgumentCaptor.forClass(Wrapper.class);
        var order = inOrder(mapper, service, products);
        order.verify(mapper).selectOne(query.capture());
        order.verify(service).getOrderInfo("order-71", 7L);
        order.verify(products).incProductStock(2, 5L, "cup", 0L, null);
        // #021 软取消：不再删单，改为带 paid=0/cancel_status=0 守卫的置「已取消」更新
        order.verify(mapper).markCancelled(71L);
        SharedString sql = (SharedString) ReflectionTestUtils.getField(query.getValue(), "lastSql");
        assertEquals("FOR UPDATE", sql.getStringValue().trim());
    }

    @Test
    void repeatedSystemTimeoutRestoresInventoryOnlyOnce() {
        enableTransactions();
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(pending(0), null);
        doReturn(view()).when(service).getOrderInfo("order-71", null);
        inventory(); when(mapper.markCancelled(71L)).thenReturn(1);
        service.cancelOrder("order-71", null);
        service.cancelOrder("order-71", null);
        verify(products, times(1)).incProductStock(2, 5L, "cup", 0L, null);
        verify(mapper, times(1)).markCancelled(71L);
    }

    @Test
    void paidOrderIsNotRestockedByLateSystemTimeout() {
        enableTransactions();
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(pending(1));
        service.cancelOrder("order-71", null);
        verify(service, never()).getOrderInfo(anyString(), any());
        verifyNoInteractions(products, lines);
        verify(mapper, never()).markCancelled(anyLong());
    }

    @Test
    void cancelledOrderCannotBeCancelledOrPaidAgain() {
        // #021：软取消后行仍在（对客展示「已取消」），但 validatePendingPayment 兜底拒绝再次取消/支付；
        // 数据库层的锁查询过滤（WHERE cancel_status=0）由集成路径覆盖。
        enableTransactions();
        StoreOrderDO cancelled = pending(0);
        cancelled.setCancelStatus(1);
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(cancelled);

        assertThrows(ServiceException.class, () -> service.cancelOrder("order-71", null));
        verify(mapper, never()).markCancelled(anyLong());
        verifyNoInteractions(products, lines);

        var param = new co.yixiang.yshop.module.order.controller.app.order.param.AppPayParam();
        param.setUni("order-71");
        param.setPaytype("yue");
        assertThrows(ServiceException.class, () -> service.pay(7L, param));
        verify(mapper, times(2)).selectOne(any(Wrapper.class));
        verifyNoInteractions(products, lines);
    }

    @Test
    void aMissingCancelledOrderDoesNotSilentlyAcknowledgePaymentSuccess() {
        when(bills.getOne(any(Wrapper.class))).thenReturn(null);
        when(mapper.selectOne(any(Wrapper.class))).thenReturn(null);
        var receipt = new co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage();
        receipt.setOrderId("order-71"); receipt.setPayType("weixin");
        receipt.setPaidAmountFen(1000L); receipt.setCurrency("CNY");
        receipt.setTransactionId("synthetic-late");
        receipt.setMerchantId("synthetic-merchant"); receipt.setAppId("synthetic-app");
        assertThrows(ServiceException.class, () -> service.paySuccessNotice(receipt));
        verify(mapper).selectOne(any(Wrapper.class));
        verifyNoInteractions(products, lines, members);
        verify(bills, never()).expend(any(), any(), any(), any(), anyDouble(), anyDouble(), any());
    }
}
