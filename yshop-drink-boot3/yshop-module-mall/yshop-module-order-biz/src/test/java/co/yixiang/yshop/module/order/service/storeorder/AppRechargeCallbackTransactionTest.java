package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import co.yixiang.yshop.module.member.dal.dataobject.userbill.UserBillDO;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import com.baomidou.mybatisplus.core.conditions.SharedString;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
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

/** Real transaction/lock coverage around the production legacy callback branch. */
class AppRechargeCallbackTransactionTest {
    static class Fixture {
        final AppStoreOrderServiceImpl service = new AppStoreOrderServiceImpl();
        final UserBillService bills = mock(UserBillService.class);
        final MemberUserService members = mock(MemberUserService.class);
        final StoreOrderMapper storeOrders = mock(StoreOrderMapper.class);
        final JdbcTemplate jdbc;
        final TransactionTemplate tx;
        Fixture() {
            com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                    new org.apache.ibatis.builder.MapperBuilderAssistant(
                            new com.baomidou.mybatisplus.core.MybatisConfiguration(), "recharge-test"), UserBillDO.class);
            JdbcDataSource source = new JdbcDataSource();
            source.setURL("jdbc:h2:mem:recharge_" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000");
            jdbc = new JdbcTemplate(source); tx = new TransactionTemplate(new DataSourceTransactionManager(source));
            jdbc.execute("CREATE TABLE bill(id BIGINT PRIMARY KEY, status INT)");
            jdbc.execute("CREATE TABLE wallet(id BIGINT PRIMARY KEY, balance DECIMAL(8,2))");
            jdbc.update("INSERT INTO bill VALUES (1,0)"); jdbc.update("INSERT INTO wallet VALUES (7,100)");
            when(bills.getOne(any(Wrapper.class))).thenAnswer(call -> {
                SharedString sql = (SharedString) ReflectionTestUtils.getField((Object) call.getArgument(0), "lastSql");
                assertEquals("FOR UPDATE", sql.getStringValue().trim());
                int status = jdbc.queryForObject("SELECT status FROM bill WHERE id=1 FOR UPDATE", Integer.class);
                return UserBillDO.builder().id(1L).uid(7L).status(status).type("recharge")
                        .number(BigDecimal.TEN).build();
            });
            when(bills.update(any(Wrapper.class))).thenAnswer(call ->
                    jdbc.update("UPDATE bill SET status=1 WHERE id=1 AND status=0") == 1);
            when(members.getById(7L)).thenReturn(MemberUserDO.builder().id(7L).build());
            doAnswer(call -> { jdbc.update("UPDATE wallet SET balance=balance+10 WHERE id=7"); return null; })
                    .when(members).incMoney(7L, BigDecimal.TEN);
            when(storeOrders.selectOne(any(Wrapper.class))).thenReturn(null);
            ReflectionTestUtils.setField(service, "billService", bills);
            ReflectionTestUtils.setField(service, "userService", members);
            ReflectionTestUtils.setField(service, "storeOrderMapper", storeOrders);
        }
        void callback() { callback(1000L); }
        void callback(long amountFen) {
            PayNoticeMessage receipt = new PayNoticeMessage();
            receipt.setOrderId("legacy-recharge"); receipt.setPayType("weixin");
            receipt.setPaidAmountFen(amountFen); receipt.setCurrency("CNY");
            receipt.setTransactionId("synthetic-recharge");
            receipt.setMerchantId("synthetic-merchant"); receipt.setAppId("synthetic-app");
            tx.execute(status -> { service.paySuccessNotice(receipt); return null; });
        }
        BigDecimal balance() { return jdbc.queryForObject("SELECT balance FROM wallet WHERE id=7", BigDecimal.class); }
    }
    @Test
    void concurrentAndRepeatedCallbacksCreditOnce() throws Exception {
        Fixture f = new Fixture(); ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Void> callback = () -> { assertTrue(start.await(3, TimeUnit.SECONDS)); f.callback(); return null; };
            Future<Void> a = workers.submit(callback), b = workers.submit(callback); start.countDown();
            a.get(7, TimeUnit.SECONDS); b.get(7, TimeUnit.SECONDS); f.callback();
            assertEquals(new BigDecimal("110.00"), f.balance());
            verify(f.members, times(1)).incMoney(7L, BigDecimal.TEN);
        } finally { workers.shutdownNow(); }
    }
    @Test
    void failedCreditRollsBackBillClaimAndAllowsTheSameCallbackToRetry() {
        Fixture f = new Fixture();
        doThrow(new IllegalStateException("credit failed")).doAnswer(call -> {
            f.jdbc.update("UPDATE wallet SET balance=balance+10 WHERE id=7"); return null;
        }).when(f.members).incMoney(7L, BigDecimal.TEN);
        assertThrows(IllegalStateException.class, f::callback);
        assertEquals(0, f.jdbc.queryForObject("SELECT status FROM bill WHERE id=1", Integer.class));
        assertEquals(new BigDecimal("100.00"), f.balance());
        f.callback(); assertEquals(new BigDecimal("110.00"), f.balance());
    }
    @Test
    void wrongAmountDoesNotClaimBillOrCreditAndStillFailsAfterPaid() {
        Fixture f = new Fixture();
        assertThrows(co.yixiang.yshop.framework.common.exception.ServiceException.class, () -> f.callback(999L));
        assertEquals(0, f.jdbc.queryForObject("SELECT status FROM bill WHERE id=1", Integer.class));
        assertEquals(new BigDecimal("100.00"), f.balance());
        f.callback();
        assertThrows(co.yixiang.yshop.framework.common.exception.ServiceException.class, () -> f.callback(1001L));
        assertEquals(new BigDecimal("110.00"), f.balance());
        verify(f.members, times(1)).incMoney(7L, BigDecimal.TEN);
    }
    @Test
    void invalidatedBillNeverCreditsMoney() {
        Fixture f = new Fixture(); f.jdbc.update("UPDATE bill SET status=-1 WHERE id=1");
        assertThrows(co.yixiang.yshop.framework.common.exception.ServiceException.class, f::callback);
        assertEquals(new BigDecimal("100.00"), f.balance());
        verify(f.members, never()).incMoney(any(), any());
    }
}
