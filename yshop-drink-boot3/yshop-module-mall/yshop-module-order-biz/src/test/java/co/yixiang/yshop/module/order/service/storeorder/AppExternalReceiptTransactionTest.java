package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.order.controller.app.order.vo.AppStoreOrderQueryVo;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.service.storeorderstatus.StoreOrderStatusService;
import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import com.baomidou.mybatisplus.core.conditions.SharedString;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real local row locks/rollback around the production external receipt method; no channel calls. */
class AppExternalReceiptTransactionTest {
    static class Fixture {
        final AppStoreOrderServiceImpl service = spy(new AppStoreOrderServiceImpl());
        final StoreOrderMapper mapper = mock(StoreOrderMapper.class);
        final UserBillService bills = mock(UserBillService.class);
        final MemberUserService members = mock(MemberUserService.class);
        final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
        final JdbcTemplate jdbc;
        final TransactionTemplate tx;

        Fixture() {
            com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                    new org.apache.ibatis.builder.MapperBuilderAssistant(
                            new com.baomidou.mybatisplus.core.MybatisConfiguration(), "receipt-test"), StoreOrderDO.class);
            JdbcDataSource source = new JdbcDataSource();
            source.setURL("jdbc:h2:mem:receipt_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000");
            jdbc = new JdbcTemplate(source);
            tx = new TransactionTemplate(new DataSourceTransactionManager(source));
            jdbc.execute("CREATE TABLE app_order(id BIGINT PRIMARY KEY, paid INT, purchase_count INT)");
            jdbc.update("INSERT INTO app_order VALUES (71,0,0)");
            when(mapper.selectOne(any(Wrapper.class))).thenAnswer(call -> {
                SharedString sql = (SharedString) ReflectionTestUtils.getField((Object) call.getArgument(0), "lastSql");
                assertEquals("FOR UPDATE", sql.getStringValue().trim());
                return jdbc.query("SELECT paid FROM app_order WHERE id=71 FOR UPDATE", (rs, i) -> {
                    StoreOrderDO row = new StoreOrderDO();
                    row.setId(71L); row.setOrderId("receipt-order"); row.setUid(7L);
                    row.setPaid(rs.getInt(1)); row.setStatus(0); row.setRefundStatus(0);
                    row.setIsSystemDel(0); row.setPayType("weixin"); row.setPayPrice(BigDecimal.TEN);
                    return row;
                }).get(0);
            });
            doAnswer(call -> {
                AppStoreOrderQueryVo row = new AppStoreOrderQueryVo();
                row.setId(71L); row.setOrderId("receipt-order"); row.setUid(7L);
                row.setPaid(jdbc.queryForObject("SELECT paid FROM app_order WHERE id=71", Integer.class));
                row.setPayPrice(BigDecimal.TEN);
                return row;
            }).when(service).getOrderInfo("receipt-order", null);
            doAnswer(call -> jdbc.update("UPDATE app_order SET paid=1 WHERE id=71") == 1)
                    .when(service).update(any(StoreOrderDO.class), any(Wrapper.class));
            doAnswer(call -> { jdbc.update("UPDATE app_order SET purchase_count=purchase_count+1 WHERE id=71"); return null; })
                    .when(members).incPayCount(7L);
            MemberUserDO member = new MemberUserDO(); member.setId(7L);
            member.setNowMoney(new BigDecimal("50.00")); member.setLoginType("h5");
            when(members.getUser(7L)).thenReturn(member);
            ReflectionTestUtils.setField(service, "storeOrderMapper", mapper);
            ReflectionTestUtils.setField(service, "billService", bills);
            ReflectionTestUtils.setField(service, "userService", members);
            ReflectionTestUtils.setField(service, "storeOrderStatusService", mock(StoreOrderStatusService.class));
            ReflectionTestUtils.setField(service, "paymentEvents", events);
        }

        void callback(long amountFen) {
            PayNoticeMessage receipt = new PayNoticeMessage();
            receipt.setOrderId("receipt-order"); receipt.setPayType("weixin");
            receipt.setPaidAmountFen(amountFen); receipt.setCurrency("CNY");
            receipt.setTransactionId("synthetic-receipt");
            receipt.setMerchantId("synthetic-merchant"); receipt.setAppId("synthetic-app");
            tx.execute(status -> { service.paySuccessNotice(receipt); return null; });
        }

        int paid() { return jdbc.queryForObject("SELECT paid FROM app_order WHERE id=71", Integer.class); }
        int purchases() { return jdbc.queryForObject("SELECT purchase_count FROM app_order WHERE id=71", Integer.class); }
    }

    @Test
    void concurrentAndRepeatedReceiptsUpdatePaidAndPurchaseCountOnce() throws Exception {
        Fixture f = new Fixture(); ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Void> callback = () -> { assertTrue(start.await(3, TimeUnit.SECONDS)); f.callback(1000L); return null; };
            Future<Void> a = workers.submit(callback), b = workers.submit(callback); start.countDown();
            a.get(7, TimeUnit.SECONDS); b.get(7, TimeUnit.SECONDS); f.callback(1000L);
            assertEquals(1, f.paid()); assertEquals(1, f.purchases());
            verify(f.bills, times(1)).expend(any(), any(), any(), any(), anyDouble(), anyDouble(), any());
        } finally { workers.shutdownNow(); }
    }

    @Test
    void wrongReceiptAmountLeavesDatabaseAndSideEffectsUnchanged() {
        Fixture f = new Fixture();
        assertThrows(ServiceException.class, () -> f.callback(999L));
        assertEquals(0, f.paid()); assertEquals(0, f.purchases());
        verifyNoInteractions(f.members, f.events);
        verify(f.bills, never()).expend(any(), any(), any(), any(), anyDouble(), anyDouble(), any());
    }

    @Test
    void failureAfterPaidUpdateRollsBackAndSameReceiptCanRetry() {
        Fixture f = new Fixture();
        doThrow(new IllegalStateException("synthetic event failure")).doNothing().when(f.events).publishEvent(any(PayNoticeMessage.class));
        assertThrows(IllegalStateException.class, () -> f.callback(1000L));
        assertEquals(0, f.paid()); assertEquals(0, f.purchases());
        f.callback(1000L);
        assertEquals(1, f.paid()); assertEquals(1, f.purchases());
    }
}
