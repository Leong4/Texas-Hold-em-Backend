package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.module.member.controller.app.user.vo.AppUserQueryVo;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.order.controller.app.order.vo.AppStoreOrderQueryVo;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeordercartinfo.StoreOrderCartInfoDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderPaymentMapper;
import co.yixiang.yshop.module.order.service.storeordercartinfo.StoreOrderCartInfoService;
import co.yixiang.yshop.module.product.service.storeproduct.AppStoreProductService;
import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import com.baomidou.mybatisplus.core.conditions.SharedString;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real row locks and transactions around the production cancellation/payment methods. */
class AppStoreOrderCancellationTransactionTest {
    static class Fixture {
        final JdbcTemplate jdbc;
        final PlatformTransactionManager transactionManager;
        final TransactionTemplate tx;
        final AppStoreOrderServiceImpl service = spy(new AppStoreOrderServiceImpl());
        final StoreOrderMapper mapper = mock(StoreOrderMapper.class);
        Fixture() {
            JdbcDataSource source = new JdbcDataSource();
            source.setURL("jdbc:h2:mem:cancel_" + UUID.randomUUID() + ";MODE=MYSQL;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000");
            jdbc = new JdbcTemplate(source);
            transactionManager = new DataSourceTransactionManager(source);
            tx = new TransactionTemplate(transactionManager);
            jdbc.execute("CREATE TABLE app_orders(id BIGINT PRIMARY KEY, paid INT, deleted INT, cancel_status INT DEFAULT 0)");
            jdbc.execute("CREATE TABLE inventory(id BIGINT PRIMARY KEY, qty INT)");
            jdbc.execute("CREATE TABLE wallet(id BIGINT PRIMARY KEY, balance DECIMAL(8,2))");
            jdbc.update("INSERT INTO app_orders VALUES (71,0,0,0)");
            jdbc.update("INSERT INTO inventory VALUES (5,0)");
            jdbc.update("INSERT INTO wallet VALUES (7,100)");
            when(mapper.selectOne(any(Wrapper.class))).thenAnswer(call -> {
                Wrapper<?> wrapper = call.getArgument(0);
                SharedString last = (SharedString) ReflectionTestUtils.getField(wrapper, "lastSql");
                assertEquals("FOR UPDATE", last.getStringValue().trim(), "production method must request the row lock");
                // #021 生产锁查询带 cancel_status=0 过滤：已取消的行对支付/回调/超时视为不存在
                return jdbc.query("SELECT paid FROM app_orders WHERE id=71 AND deleted=0 AND cancel_status=0 FOR UPDATE", (rs, i) -> {
                    StoreOrderDO row = new StoreOrderDO(); row.setId(71L); row.setOrderId("order-71"); row.setUid(7L);
                    row.setPaid(rs.getInt(1)); row.setStatus(0); row.setRefundStatus(0); row.setIsSystemDel(0); row.setPayPrice(BigDecimal.TEN);
                    row.setCancelStatus(0);
                    return row;
                }).stream().findFirst().orElse(null);
            });
            // #021 软取消：markCancelled 带 paid=0/cancel_status=0 守卫，模拟真实条件更新
            when(mapper.markCancelled(71L)).thenAnswer(call ->
                jdbc.update("UPDATE app_orders SET paid=0, cancel_status=1 WHERE id=71 AND paid=0 AND cancel_status=0"));
            doAnswer(call -> jdbc.query("SELECT paid FROM app_orders WHERE id=71 AND deleted=0", (rs, i) -> {
                AppStoreOrderQueryVo row = new AppStoreOrderQueryVo(); row.setId(71L); row.setOrderId("order-71"); row.setUid(7L);
                row.setPaid(rs.getInt(1)); row.setStatus(0); row.setRefundStatus(0); row.setCouponId(0); return row;
            }).stream().findFirst().orElse(null)).when(service).getOrderInfo(eq("order-71"), any());
            StoreOrderCartInfoService lines = mock(StoreOrderCartInfoService.class);
            StoreOrderCartInfoDO line = new StoreOrderCartInfoDO(); line.setProductId(5L); line.setNumber(2); line.setSpec("cup");
            when(lines.list(any(Wrapper.class))).thenReturn(List.of(line));
            AppStoreProductService products = mock(AppStoreProductService.class);
            doAnswer(call -> { jdbc.update("UPDATE inventory SET qty=qty+2 WHERE id=5"); return null; })
                    .when(products).incProductStock(2, 5L, "cup", 0L, null);
            MemberUserService members = mock(MemberUserService.class);
            AppUserQueryVo member = new AppUserQueryVo(); member.setNowMoney(new BigDecimal("100.00"));
            when(members.getAppUser(7L)).thenReturn(member);
            doAnswer(call -> { jdbc.update("UPDATE wallet SET balance=balance-10 WHERE id=7"); return null; })
                    .when(members).decPrice(7L, BigDecimal.TEN);
            doAnswer(call -> { jdbc.update("UPDATE app_orders SET paid=1 WHERE id=71"); return null; })
                    .when(service).paySuccess("order-71", "yue");
            ReflectionTestUtils.setField(service, "transactionManager", transactionManager);
            ReflectionTestUtils.setField(service, "storeOrderMapper", mapper);
            ReflectionTestUtils.setField(service, "wechatV3OrderPaymentMapper", mock(WechatV3OrderPaymentMapper.class));
            ReflectionTestUtils.setField(service, "wechatV3Gateway", mock(WechatV3Gateway.class));
            ReflectionTestUtils.setField(service, "storeOrderCartInfoService", lines);
            ReflectionTestUtils.setField(service, "appStoreProductService", products);
            ReflectionTestUtils.setField(service, "userService", members);
        }
        void transaction(Runnable body) { tx.execute(status -> { body.run(); return null; }); }
        int stock() { return jdbc.queryForObject("SELECT qty FROM inventory WHERE id=5", Integer.class); }
    }

    @Test
    void twoConcurrentTimeoutsReturnStockOnlyOnce() throws Exception {
        Fixture f = new Fixture(); ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Callable<Void> cancel = () -> { assertTrue(start.await(3, TimeUnit.SECONDS)); f.transaction(() -> f.service.cancelOrder("order-71", null)); return null; };
            Future<Void> first = workers.submit(cancel), second = workers.submit(cancel); start.countDown();
            first.get(7, TimeUnit.SECONDS); second.get(7, TimeUnit.SECONDS);
            assertEquals(2, f.stock());
        } finally { workers.shutdownNow(); }
    }

    @Test
    void timeoutWaitsForCommittedBalancePaymentAndDoesNotReturnItsStock() throws Exception {
        Fixture f = new Fixture(); ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch paymentWritten = new CountDownLatch(1), allowCommit = new CountDownLatch(1);
        try {
            Future<?> payment = workers.submit(() -> f.transaction(() -> {
                f.service.yuePay("order-71", 7L); paymentWritten.countDown();
                try { assertTrue(allowCommit.await(4, TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new IllegalStateException(e); }
            }));
            assertTrue(paymentWritten.await(4, TimeUnit.SECONDS));
            Future<?> timeout = workers.submit(() -> f.transaction(() -> f.service.cancelOrder("order-71", null)));
            allowCommit.countDown(); payment.get(7, TimeUnit.SECONDS); timeout.get(7, TimeUnit.SECONDS);
            assertEquals(0, f.stock());
            assertEquals(new BigDecimal("90.00"), f.jdbc.queryForObject("SELECT balance FROM wallet WHERE id=7", BigDecimal.class));
            assertEquals(0, f.jdbc.queryForObject("SELECT deleted FROM app_orders WHERE id=71", Integer.class));
            // #021：已支付订单不可被超时取消 —— 行保留且 cancel_status 仍为 0
            assertEquals(0, f.jdbc.queryForObject("SELECT cancel_status FROM app_orders WHERE id=71", Integer.class));
        } finally { allowCommit.countDown(); workers.shutdownNow(); }
    }
}
