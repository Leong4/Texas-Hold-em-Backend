package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.enums.OrderInfoEnum;
import co.yixiang.yshop.framework.test.core.ut.BaseMockitoUnitTest;
import co.yixiang.yshop.module.member.controller.app.user.vo.AppUserQueryVo;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.order.controller.app.order.param.AppPayParam;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.enums.PayTypeEnum;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

/**
 * Verifies the transaction boundary at the real app payment entry point.
 */
class AppStoreOrderServiceTransactionTest extends BaseMockitoUnitTest {

    @Mock
    private StoreOrderMapper storeOrderMapper;
    @Mock
    private MemberUserService userService;

    private JdbcTemplate jdbc;
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void setUpDatabase() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:pay_tx_" + UUID.randomUUID().toString().replace("-", "")
                + ";MODE=MYSQL;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE TABLE member_wallet (uid BIGINT PRIMARY KEY, balance DECIMAL(20, 2) NOT NULL)");
        jdbc.update("INSERT INTO member_wallet(uid, balance) VALUES (?, ?)", 17L, new BigDecimal("100.00"));
        transactionManager = new JdbcTransactionManager(dataSource);
    }

    @Test
    void payYue_throughSpringTransactionProxy_rollsBackDebitAfterPostDebitFailure() {
        String orderId = "order-yue-transaction";
        Long uid = 17L;
        BigDecimal amount = new BigDecimal("30.00");
        AppStoreOrderServiceImpl target = spy(new AppStoreOrderServiceImpl());
        ReflectionTestUtils.setField(target, "storeOrderMapper", storeOrderMapper);
        ReflectionTestUtils.setField(target, "userService", userService);

        StoreOrderDO pendingOrder = new StoreOrderDO();
        pendingOrder.setOrderId(orderId);
        pendingOrder.setUid(uid);
        pendingOrder.setPaid(OrderInfoEnum.PAY_STATUS_0.getValue());
        pendingOrder.setStatus(OrderInfoEnum.STATUS_0.getValue());
        pendingOrder.setRefundStatus(OrderInfoEnum.REFUND_STATUS_0.getValue());
        pendingOrder.setIsSystemDel(0);
        pendingOrder.setPayPrice(amount);
        when(storeOrderMapper.selectOne(any(Wrapper.class))).thenReturn(pendingOrder);

        MemberUserDO member = new MemberUserDO();
        member.setId(uid);
        when(userService.getUser(uid)).thenReturn(member);
        AppUserQueryVo appUser = new AppUserQueryVo();
        appUser.setNowMoney(new BigDecimal("100.00"));
        when(userService.getAppUser(uid)).thenReturn(appUser);

        AtomicBoolean debitSawTransaction = new AtomicBoolean(false);
        doAnswer(invocation -> {
            debitSawTransaction.set(TransactionSynchronizationManager.isActualTransactionActive());
            BigDecimal debit = invocation.getArgument(1, BigDecimal.class);
            jdbc.update("UPDATE member_wallet SET balance = balance - ? WHERE uid = ?", debit, uid);
            return null;
        }).when(userService).decPrice(eq(uid), eq(amount));

        doThrow(new IllegalStateException("synthetic payment-success failure"))
                .when(target).paySuccess(orderId, PayTypeEnum.YUE.getValue());

        AppPayParam param = new AppPayParam();
        param.setUni(orderId);
        param.setPaytype(PayTypeEnum.YUE.getValue());

        ProxyFactory proxyFactory = new ProxyFactory(target);
        TransactionInterceptor transactionInterceptor = new TransactionInterceptor();
        transactionInterceptor.setTransactionManager(transactionManager);
        transactionInterceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        proxyFactory.addAdvice(transactionInterceptor);
        AppStoreOrderService proxy = (AppStoreOrderService) proxyFactory.getProxy();

        assertThrows(IllegalStateException.class, () -> proxy.pay(uid, param));

        assertTrue(debitSawTransaction.get(), "decPrice must run inside pay() transaction");
        assertEquals(new BigDecimal("100.00"), jdbc.queryForObject(
                "SELECT balance FROM member_wallet WHERE uid = ?", BigDecimal.class, uid));
    }
}
