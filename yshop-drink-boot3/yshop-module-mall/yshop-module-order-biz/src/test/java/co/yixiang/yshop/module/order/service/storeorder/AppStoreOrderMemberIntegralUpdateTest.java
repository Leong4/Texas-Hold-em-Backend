package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.enums.CommonStatusEnum;
import co.yixiang.yshop.framework.common.enums.OrderInfoEnum;
import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.module.member.controller.admin.user.vo.UserUpdateMoneyReqVO;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.dal.mysql.user.MemberUserMapper;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.user.MemberUserServiceImpl;
import co.yixiang.yshop.module.member.service.user.UserServiceImpl;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.order.controller.app.order.vo.AppStoreOrderQueryVo;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.enums.ErrorCodeConstants;
import co.yixiang.yshop.module.order.service.storeordercartinfo.StoreOrderCartInfoService;
import co.yixiang.yshop.module.order.service.storeorderstatus.StoreOrderStatusService;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.service.storeshop.AppStoreShopService;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.net.URI;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import co.yixiang.yshop.framework.common.exception.ServiceException;

/** Real member mapper SQL against isolated H2 or an explicitly verified disposable MySQL schema. */
class AppStoreOrderMemberIntegralUpdateTest {

    private static final String JDBC_URL_PROPERTY = "order.member.adjust.audit.jdbc-url";
    private static final String JDBC_USER_PROPERTY = "order.member.adjust.audit.jdbc-user";
    private static final String JDBC_PASSWORD_PROPERTY = "order.member.adjust.audit.jdbc-password";
    private static final String EXPECTED_DATADIR_PROPERTY = "order.member.adjust.audit.expected-datadir";
    private static final String MYSQL_AUDIT_SCHEMA = "river_p0_member_adjust";
    private static final Long MEMBER_ID = 92001L;
    private static final Long OTHER_MEMBER_ID = 92002L;
    private static final long GAIN_REWARD_ORDER_ID = 811L;
    private static final long REFUND_MARK_ORDER_ID = 812L;
    private static final long TAKE_SUCCESS_ORDER_ID = 901L;
    private static final long TAKE_FAILURE_ORDER_ID = 902L;
    private static final long TAKE_MISSING_MEMBER_ORDER_ID = 903L;
    private static final long TAKE_UPDATE_ZERO_ORDER_ID = 904L;
    private static final long REFUND_MARK_ZERO_ORDER_ID = 905L;
    private static final String OWN_ORDER_ID_PLACEHOLDERS = "?, ?, ?, ?, ?, ?, ?";
    private static final String OWN_REWARD_KEY_PLACEHOLDERS = "?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?";

    private DataSource dataSource;
    private JdbcTemplate jdbc;
    private MemberUserMapper mapper;
    private StoreOrderMapper storeOrderMapper;
    private MemberUserService userService;
    private UserBillService billService;
    private StoreOrderStatusService statusService;
    private AppStoreOrderServiceImpl orderService;
    private StoreOrderCartInfoService cartInfoService;
    private AppStoreShopService shopService;

    @BeforeEach
    void setUpIsolatedMapper() throws Exception {
        String jdbcUrl = System.getProperty(JDBC_URL_PROPERTY);
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            jdbcUrl = "jdbc:h2:mem:order_member_integral_"
                    + java.util.UUID.randomUUID().toString().replace("-", "")
                    + ";MODE=MYSQL;DB_CLOSE_DELAY=-1;DATABASE_TO_UPPER=false";
        }
        URI mysqlTarget = validateJdbcUrl(jdbcUrl);
        boolean mysql = mysqlTarget != null;
        String jdbcUser = System.getProperty(JDBC_USER_PROPERTY, mysql ? "" : "sa");
        if (mysql && jdbcUser.isBlank()) {
            throw new IllegalStateException(JDBC_USER_PROPERTY + " is required for isolated MySQL tests");
        }
        DriverManagerDataSource driverManagerDataSource = new DriverManagerDataSource();
        driverManagerDataSource.setUrl(jdbcUrl);
        driverManagerDataSource.setUsername(jdbcUser);
        driverManagerDataSource.setPassword(System.getProperty(JDBC_PASSWORD_PROPERTY, ""));
        driverManagerDataSource.setDriverClassName(mysql ? "com.mysql.cj.jdbc.Driver" : "org.h2.Driver");
        dataSource = driverManagerDataSource;
        verifyDatabaseTarget(dataSource, mysqlTarget);

        jdbc = new JdbcTemplate(dataSource);
        String wxProfileType = mysql ? "TEXT" : "CLOB";
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS yshop_user (
                    id BIGINT PRIMARY KEY,
                    username VARCHAR(255), password VARCHAR(255), real_name VARCHAR(25),
                    birthday VARCHAR(100), card_id VARCHAR(20), mark VARCHAR(255),
                    partner_id INT, group_id INT, nickname VARCHAR(100), avatar VARCHAR(256),
                    mobile VARCHAR(15), login_date TIMESTAMP, login_ip VARCHAR(255),
                    register_ip VARCHAR(255), add_ip VARCHAR(100), creator VARCHAR(64),
                    create_time TIMESTAMP, updater VARCHAR(64), update_time TIMESTAMP,
                    last_ip VARCHAR(100), now_money DECIMAL(12,2), brokerage_price DECIMAL(12,2),
                    integral DECIMAL(12,2), sign_num INT, status TINYINT, level TINYINT,
                    spread_uid BIGINT, spread_time TIMESTAMP, user_type VARCHAR(32),
                    is_promoter TINYINT, pay_count INT, spread_count INT, addres VARCHAR(255),
                    adminid INT, login_type VARCHAR(36), openid VARCHAR(100),
                    routine_openid VARCHAR(100), gender TINYINT, wx_profile %s,
                    tenant_id BIGINT, deleted TINYINT NOT NULL DEFAULT 0
                )
                """.formatted(wxProfileType));
        createStoreOrderTables();
        clearOwnOrderTestData();
        jdbc.update("DELETE FROM yshop_user WHERE id = ?", MEMBER_ID);
        jdbc.update("INSERT INTO yshop_user(id, status, now_money, integral, deleted) VALUES (?, ?, 0.00, 20.00, 0)",
                MEMBER_ID, CommonStatusEnum.ENABLE.getStatus());

        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        var global = new GlobalConfig();
        global.setDbConfig(new GlobalConfig.DbConfig().setIdType(IdType.AUTO)
                .setLogicDeleteField("deleted").setLogicDeleteValue("1").setLogicNotDeleteValue("0"));
        GlobalConfigUtils.setGlobalConfig(config, global);
        config.addMapper(MemberUserMapper.class);
        config.addMapper(StoreOrderMapper.class);
        var factoryBean = new MybatisSqlSessionFactoryBean();
        factoryBean.setDataSource(dataSource);
        factoryBean.setConfiguration(config);
        factoryBean.setGlobalConfig(global);
        factoryBean.afterPropertiesSet();
        var sqlSessionFactory = factoryBean.getObject();
        mapper = new SqlSessionTemplate(sqlSessionFactory).getMapper(MemberUserMapper.class);
        storeOrderMapper = new SqlSessionTemplate(sqlSessionFactory).getMapper(StoreOrderMapper.class);

        userService = mock(MemberUserService.class);
        billService = mock(UserBillService.class);
        statusService = mock(StoreOrderStatusService.class);
        orderService = new AppStoreOrderServiceImpl();
        ReflectionTestUtils.setField(orderService, "userService", userService);
        ReflectionTestUtils.setField(orderService, "storeOrderMapper", storeOrderMapper);
        ReflectionTestUtils.setField(orderService, "billService", billService);
        ReflectionTestUtils.setField(orderService, "storeOrderStatusService", statusService);
        ReflectionTestUtils.setField(orderService, "transactionManager", new JdbcTransactionManager(dataSource));
        ReflectionTestUtils.setField(orderService, "baseMapper", storeOrderMapper);
        cartInfoService = mock(StoreOrderCartInfoService.class);
        shopService = mock(AppStoreShopService.class);
        StoreShopDO shop = new StoreShopDO();
        shop.setId(1L);
        when(shopService.getById(1L)).thenReturn(shop);
        doReturn(List.of()).when(cartInfoService).list(any(Wrapper.class));
        ReflectionTestUtils.setField(orderService, "storeOrderCartInfoService", cartInfoService);
        ReflectionTestUtils.setField(orderService, "appStoreShopService", shopService);
    }

    @AfterEach
    void removeOnlyTestMemberRow() {
        if (jdbc != null) {
            jdbc.update("DELETE FROM yshop_user WHERE id = ?", MEMBER_ID);
            clearOwnOrderTestData();
        }
    }

    private void createStoreOrderTables() {
        jdbc.execute("""
                CREATE TABLE IF NOT EXISTS yshop_store_order (
                    id BIGINT PRIMARY KEY, order_id VARCHAR(64), extend_order_id VARCHAR(64), uid BIGINT,
                    real_name VARCHAR(64), user_phone VARCHAR(32), user_address VARCHAR(255), cart_id VARCHAR(255),
                    freight_price DECIMAL(12,2), total_num INT, total_price DECIMAL(12,2),
                    total_postage DECIMAL(12,2), pay_price DECIMAL(12,2), pay_postage DECIMAL(12,2),
                    deduction_price DECIMAL(12,2), coupon_id INT, coupon_price DECIMAL(12,2),
                    discount_type TINYINT,
                    paid INT, pay_time TIMESTAMP, pay_type VARCHAR(32), pay_asset VARCHAR(32),
                    drink_card_tenths_payable BIGINT, drink_card_shop_id BIGINT, order_type VARCHAR(32),
                    status INT, refund_status INT, refund_reason_wap_img VARCHAR(255),
                    refund_reason_wap_explain VARCHAR(255), refund_reason_time TIMESTAMP,
                    refund_reason_wap VARCHAR(255), refund_reason VARCHAR(255), refund_price DECIMAL(12,2), refunded_fen BIGINT NOT NULL DEFAULT 0,
                    delivery_sn VARCHAR(64), delivery_name VARCHAR(64), delivery_type VARCHAR(32),
                    delivery_id VARCHAR(64), delivery_time TIMESTAMP, gain_integral DECIMAL(12,2),
                    use_integral DECIMAL(12,2), pay_integral DECIMAL(12,2), back_integral DECIMAL(12,2),
                    mark VARCHAR(255), `unique` VARCHAR(64), remark VARCHAR(255), mer_id INT,
                    combination_id BIGINT, pink_id BIGINT, cost DECIMAL(12,2), seckill_id BIGINT,
                    bargain_id INT, verify_code VARCHAR(64), store_id INT, shipping_type INT,
                    is_channel INT, is_system_del INT, shop_id BIGINT, shop_name VARCHAR(128),
                    get_time TIMESTAMP, number_id BIGINT, out_trade_no VARCHAR(128),
                    create_time TIMESTAMP, update_time TIMESTAMP, creator VARCHAR(64), updater VARCHAR(64),
                    deleted TINYINT NOT NULL DEFAULT 0,
                    cancel_status TINYINT NOT NULL DEFAULT 0
                )
                """);
        jdbc.execute("CREATE TABLE IF NOT EXISTS p0_take_status_log "
                + "(order_id BIGINT NOT NULL, uid BIGINT NOT NULL, change_type VARCHAR(64) NOT NULL)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS p0_take_reward_bill "
                + "(order_id VARCHAR(64) NOT NULL, uid BIGINT NOT NULL, amount DECIMAL(12,2) NOT NULL, "
                + "balance DECIMAL(12,2) NOT NULL)");
    }

    private void clearOwnOrderTestData() {
        if (jdbc == null) {
            return;
        }
        jdbc.update("DELETE FROM p0_take_status_log WHERE uid = ? AND order_id IN ("
                        + OWN_ORDER_ID_PLACEHOLDERS + ")", ownOrderIdArguments());
        jdbc.update("DELETE FROM p0_take_reward_bill WHERE uid = ? AND order_id IN ("
                        + OWN_REWARD_KEY_PLACEHOLDERS + ")", ownRewardKeyArguments());
        jdbc.update("DELETE FROM yshop_store_order WHERE uid = ? AND id IN ("
                        + OWN_ORDER_ID_PLACEHOLDERS + ")", ownOrderIdArguments());
        assertNoOwnOrderTestData();
    }

    private Object[] ownOrderIdArguments() {
        return new Object[]{MEMBER_ID, GAIN_REWARD_ORDER_ID, REFUND_MARK_ORDER_ID, TAKE_SUCCESS_ORDER_ID,
                TAKE_FAILURE_ORDER_ID, TAKE_MISSING_MEMBER_ORDER_ID, TAKE_UPDATE_ZERO_ORDER_ID,
                REFUND_MARK_ZERO_ORDER_ID};
    }

    private Object[] ownRewardKeyArguments() {
        // Numeric keys are production extendField values; p0-take-* entries clean this fixture's older aliases.
        return new Object[]{MEMBER_ID,
                Long.toString(GAIN_REWARD_ORDER_ID), orderCode(GAIN_REWARD_ORDER_ID),
                Long.toString(REFUND_MARK_ORDER_ID), orderCode(REFUND_MARK_ORDER_ID),
                Long.toString(TAKE_SUCCESS_ORDER_ID), orderCode(TAKE_SUCCESS_ORDER_ID),
                Long.toString(TAKE_FAILURE_ORDER_ID), orderCode(TAKE_FAILURE_ORDER_ID),
                Long.toString(TAKE_MISSING_MEMBER_ORDER_ID), orderCode(TAKE_MISSING_MEMBER_ORDER_ID),
                Long.toString(TAKE_UPDATE_ZERO_ORDER_ID), orderCode(TAKE_UPDATE_ZERO_ORDER_ID),
                Long.toString(REFUND_MARK_ZERO_ORDER_ID), orderCode(REFUND_MARK_ZERO_ORDER_ID)};
    }

    private void assertNoOwnOrderTestData() {
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM p0_take_status_log WHERE uid = ? AND order_id IN ("
                        + OWN_ORDER_ID_PLACEHOLDERS + ")", Integer.class, ownOrderIdArguments()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM p0_take_reward_bill WHERE uid = ? AND order_id IN ("
                        + OWN_REWARD_KEY_PLACEHOLDERS + ")", Integer.class, ownRewardKeyArguments()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_store_order WHERE uid = ? AND id IN ("
                        + OWN_ORDER_ID_PLACEHOLDERS + ")", Integer.class, ownOrderIdArguments()));
    }

    private MemberUserServiceImpl actualMemberService(MemberUserMapper memberMapper) {
        MemberUserServiceImpl service = new MemberUserServiceImpl();
        ReflectionTestUtils.setField(service, "memberUserMapper", memberMapper);
        ReflectionTestUtils.setField(service, "baseMapper", memberMapper);
        return service;
    }

    private AppStoreOrderServiceImpl takeService(MemberUserService memberService) {
        AppStoreOrderServiceImpl service = new AppStoreOrderServiceImpl();
        configureTakeOrderService(service, memberService);
        return service;
    }

    private void configureTakeOrderService(AppStoreOrderServiceImpl service, MemberUserService memberService) {
        ReflectionTestUtils.setField(service, "storeOrderMapper", storeOrderMapper);
        ReflectionTestUtils.setField(service, "baseMapper", storeOrderMapper);
        ReflectionTestUtils.setField(service, "userService", memberService);
        ReflectionTestUtils.setField(service, "billService", billService);
        ReflectionTestUtils.setField(service, "storeOrderStatusService", statusService);
        ReflectionTestUtils.setField(service, "storeOrderCartInfoService", cartInfoService);
        ReflectionTestUtils.setField(service, "appStoreShopService", shopService);
        ReflectionTestUtils.setField(service, "transactionManager", new JdbcTransactionManager(dataSource));
    }

    private void configureTakeOrderLedgerWrites(boolean failRewardBill) {
        doAnswer(invocation -> {
            jdbc.update("INSERT INTO p0_take_status_log(order_id, uid, change_type) VALUES (?, ?, ?)",
                    invocation.getArgument(1, Long.class), invocation.getArgument(0, Long.class),
                    invocation.getArgument(2, String.class));
            return null;
        }).when(statusService).create(anyLong(), anyLong(), anyString(), anyString());
        doAnswer(invocation -> {
            // Production passes StoreOrderDO.id as UserBillService's extendField, not the business order code.
            String orderId = invocation.getArgument(7, String.class);
            jdbc.update("INSERT INTO p0_take_reward_bill(order_id, uid, amount, balance) VALUES (?, ?, ?, ?)",
                    orderId, invocation.getArgument(0, Long.class), invocation.getArgument(4, Double.class),
                    invocation.getArgument(5, Double.class));
            if (failRewardBill) {
                throw new IllegalStateException("synthetic reward bill failure");
            }
            return null;
        }).when(billService).income(anyLong(), anyString(), anyString(), anyString(), anyDouble(), anyDouble(),
                anyString(), anyString());
    }

    private void insertOrder(long id, int paid, int status, BigDecimal gainIntegral,
                             BigDecimal payIntegral, BigDecimal backIntegral) {
        jdbc.update("""
                INSERT INTO yshop_store_order (
                    id, order_id, uid, paid, status, refund_status, gain_integral, use_integral,
                    pay_integral, back_integral, is_system_del, shop_id, create_time, pink_id,
                    order_type, pay_type, deleted
                ) VALUES (?, ?, ?, ?, ?, 0, ?, 0, ?, ?, 0, 1, ?, 0, 'takein', 'yue', 0)
                """,
                id, orderCode(id), MEMBER_ID, paid, status, gainIntegral, payIntegral, backIntegral,
                java.sql.Timestamp.valueOf(LocalDateTime.now().minusMinutes(1)));
    }

    private String orderCode(long id) {
        return "p0-take-" + id;
    }

    private BigDecimal memberIntegral(long uid) {
        return jdbc.queryForObject("SELECT integral FROM yshop_user WHERE id = ?", BigDecimal.class, uid);
    }

    private int orderStatus(long orderId) {
        return jdbc.queryForObject("SELECT status FROM yshop_store_order WHERE id = ?", Integer.class, orderId);
    }

    private int statusLogCount(long orderId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM p0_take_status_log WHERE order_id = ? AND uid = ?",
                Integer.class, orderId, MEMBER_ID);
    }

    private int rewardBillCount(long orderId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM p0_take_reward_bill WHERE order_id = ? AND uid = ?",
                Integer.class, Long.toString(orderId), MEMBER_ID);
    }

    @Test
    void takeOrderRewardDoesNotRestoreStatusOrLoseConcurrentIntegral() {
        MemberUserDO staleMember = staleEnabledMember();
        AtomicBoolean interleaved = new AtomicBoolean();
        when(userService.getUser(MEMBER_ID)).thenAnswer(invocation -> interleaved.get() ? currentMember() : staleMember);
        interleaveDisableWithIntegralChange(interleaved);

        AppStoreOrderQueryVo order = new AppStoreOrderQueryVo();
        order.setUid(MEMBER_ID);
        order.setId(811L);
        order.setGainIntegral(new BigDecimal("5.00"));

        ReflectionTestUtils.invokeMethod(orderService, "gainUserIntegral", order);

        assertEquals(CommonStatusEnum.DISABLE.getStatus(), jdbc.queryForObject(
                "SELECT status FROM yshop_user WHERE id = ?", Integer.class, MEMBER_ID));
        assertIntegral("28.00");
        ArgumentCaptor<Double> billBalance = ArgumentCaptor.forClass(Double.class);
        verify(billService).income(eq(MEMBER_ID), eq("购买商品赠送积分"), anyString(), anyString(), eq(5.0),
                billBalance.capture(), anyString(), eq("811"));
        assertEquals(28.0, billBalance.getValue());
    }

    @Test
    void legacyIntegralRefundHelperDoesNotRestoreStatusOrLoseConcurrentIntegral() {
        MemberUserDO staleMember = staleEnabledMember();
        AtomicBoolean interleaved = new AtomicBoolean();
        when(userService.getById(MEMBER_ID)).thenAnswer(invocation -> interleaved.get() ? currentMember() : staleMember);
        interleaveDisableWithIntegralChange(interleaved);

        AppStoreOrderQueryVo order = new AppStoreOrderQueryVo();
        order.setUid(MEMBER_ID);
        order.setId(812L);
        order.setPaid(OrderInfoEnum.PAY_STATUS_0.getValue());
        order.setStatus(OrderInfoEnum.STATUS_0.getValue());
        order.setRefundStatus(OrderInfoEnum.REFUND_STATUS_0.getValue());
        order.setPayIntegral(new BigDecimal("4.00"));
        order.setUseIntegral(BigDecimal.ZERO);
        order.setBackIntegral(BigDecimal.ZERO);
        insertOrder(REFUND_MARK_ORDER_ID, OrderInfoEnum.PAY_STATUS_0.getValue(),
                OrderInfoEnum.STATUS_0.getValue(), BigDecimal.ZERO, new BigDecimal("4.00"), BigDecimal.ZERO);

        ReflectionTestUtils.invokeMethod(orderService, "regressionIntegral", order, 0);

        assertEquals(CommonStatusEnum.DISABLE.getStatus(), jdbc.queryForObject(
                "SELECT status FROM yshop_user WHERE id = ?", Integer.class, MEMBER_ID));
        assertIntegral("27.00");
        ArgumentCaptor<Double> billBalance = ArgumentCaptor.forClass(Double.class);
        verify(billService).income(eq(MEMBER_ID), eq("积分回退"), anyString(), anyString(), eq(4.0),
                billBalance.capture(), anyString(), eq("812"));
        assertEquals(27.0, billBalance.getValue());
    }

    @Test
    void concurrentTakeOrderAwardsIntegralAndRecordsCompletionOnlyOnce() throws Exception {
        insertOrder(TAKE_SUCCESS_ORDER_ID, OrderInfoEnum.PAY_STATUS_1.getValue(),
                OrderInfoEnum.STATUS_0.getValue(), new BigDecimal("5.00"), BigDecimal.ZERO, BigDecimal.ZERO);
        configureTakeOrderLedgerWrites(false);
        MemberUserServiceImpl memberService = actualMemberService(mapper);
        DelayedReadOrderService service = new DelayedReadOrderService();
        configureTakeOrderService(service, memberService);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> first = executor.submit(() -> attemptTakeOrder(service, start));
            Future<Integer> second = executor.submit(() -> attemptTakeOrder(service, start));
            start.countDown();

            int firstResult = first.get(10, TimeUnit.SECONDS);
            int secondResult = second.get(10, TimeUnit.SECONDS);

            assertEquals(1, (firstResult == 0 ? 1 : 0) + (secondResult == 0 ? 1 : 0));
            assertEquals(1, (firstResult == ErrorCodeConstants.ORDER_STATUS_FINISH.getCode() ? 1 : 0)
                    + (secondResult == ErrorCodeConstants.ORDER_STATUS_FINISH.getCode() ? 1 : 0));
            assertEquals(OrderInfoEnum.STATUS_3.getValue(), orderStatus(TAKE_SUCCESS_ORDER_ID));
            assertIntegral("25.00");
            assertEquals(1, statusLogCount(TAKE_SUCCESS_ORDER_ID));
            assertEquals(1, rewardBillCount(TAKE_SUCCESS_ORDER_ID));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentTakeOrderRequestsBothWaitForTheOwnedOrderLock() throws Exception {
        insertOrder(TAKE_SUCCESS_ORDER_ID, OrderInfoEnum.PAY_STATUS_1.getValue(),
                OrderInfoEnum.STATUS_0.getValue(), new BigDecimal("5.00"), BigDecimal.ZERO, BigDecimal.ZERO);
        configureTakeOrderLedgerWrites(false);

        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch selectOneAttempts = new CountDownLatch(2);
        StoreOrderMapper countingMapper = (StoreOrderMapper) Proxy.newProxyInstance(
                StoreOrderMapper.class.getClassLoader(), new Class<?>[]{StoreOrderMapper.class},
                (proxy, method, args) -> {
                    if ("selectOne".equals(method.getName())) {
                        // Count immediately before the mapper executes the lock query.
                        selectOneAttempts.countDown();
                    }
                    try {
                        return method.invoke(storeOrderMapper, args);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                });
        AppStoreOrderServiceImpl service = takeService(actualMemberService(mapper));
        ReflectionTestUtils.setField(service, "storeOrderMapper", countingMapper);
        ReflectionTestUtils.setField(service, "baseMapper", countingMapper);

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try (Connection lockHolder = dataSource.getConnection()) {
            lockHolder.setAutoCommit(false);
            try (PreparedStatement statement = lockHolder.prepareStatement(
                    "SELECT id FROM yshop_store_order WHERE id = ? FOR UPDATE")) {
                statement.setLong(1, TAKE_SUCCESS_ORDER_ID);
                try (ResultSet result = statement.executeQuery()) {
                    assertTrue(result.next(), "the independent transaction must lock the target order row");
                }
            }

            Future<Integer> first = executor.submit(() -> attemptTakeOrder(service, start));
            Future<Integer> second = executor.submit(() -> attemptTakeOrder(service, start));
            start.countDown();
            assertTrue(selectOneAttempts.await(5, TimeUnit.SECONDS),
                    "both take requests must reach the mapper lock query");
            try {
                assertFalse(first.isDone(), "first request must still wait while the third transaction holds the row");
                assertFalse(second.isDone(), "second request must still wait while the third transaction holds the row");
            } finally {
                lockHolder.commit();
            }

            int firstResult = first.get(10, TimeUnit.SECONDS);
            int secondResult = second.get(10, TimeUnit.SECONDS);
            assertEquals(1, (firstResult == 0 ? 1 : 0) + (secondResult == 0 ? 1 : 0));
            assertEquals(1, (firstResult == ErrorCodeConstants.ORDER_STATUS_FINISH.getCode() ? 1 : 0)
                    + (secondResult == ErrorCodeConstants.ORDER_STATUS_FINISH.getCode() ? 1 : 0));
            assertEquals(OrderInfoEnum.STATUS_3.getValue(), orderStatus(TAKE_SUCCESS_ORDER_ID));
            assertIntegral("25.00");
            assertEquals(1, statusLogCount(TAKE_SUCCESS_ORDER_ID));
            assertEquals(1, rewardBillCount(TAKE_SUCCESS_ORDER_ID));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void takeOrderRejectsAnotherMembersOrderWithoutChangingStateOrLedger() {
        insertOrder(TAKE_SUCCESS_ORDER_ID, OrderInfoEnum.PAY_STATUS_1.getValue(),
                OrderInfoEnum.STATUS_0.getValue(), new BigDecimal("5.00"), BigDecimal.ZERO, BigDecimal.ZERO);
        configureTakeOrderLedgerWrites(false);
        AppStoreOrderServiceImpl service = takeService(actualMemberService(mapper));

        ServiceException error = assertThrows(ServiceException.class,
                () -> service.takeOrder(orderCode(TAKE_SUCCESS_ORDER_ID), OTHER_MEMBER_ID));

        assertEquals(ErrorCodeConstants.STORE_ORDER_NOT_EXISTS.getCode(), error.getCode());
        assertEquals(OrderInfoEnum.STATUS_0.getValue(), orderStatus(TAKE_SUCCESS_ORDER_ID));
        assertIntegral("20.00");
        assertEquals(0, statusLogCount(TAKE_SUCCESS_ORDER_ID));
        assertEquals(0, rewardBillCount(TAKE_SUCCESS_ORDER_ID));
    }

    @Test
    void takeOrderRewardFailureRollsBackOrderStatusAndLedgerWrites() {
        insertOrder(TAKE_FAILURE_ORDER_ID, OrderInfoEnum.PAY_STATUS_1.getValue(),
                OrderInfoEnum.STATUS_0.getValue(), new BigDecimal("5.00"), BigDecimal.ZERO, BigDecimal.ZERO);
        configureTakeOrderLedgerWrites(true);
        AppStoreOrderServiceImpl service = takeService(actualMemberService(mapper));

        assertThrows(IllegalStateException.class, () -> service.takeOrder(orderCode(TAKE_FAILURE_ORDER_ID), MEMBER_ID));

        assertEquals(OrderInfoEnum.STATUS_0.getValue(), orderStatus(TAKE_FAILURE_ORDER_ID));
        assertIntegral("20.00");
        assertEquals(0, statusLogCount(TAKE_FAILURE_ORDER_ID));
        assertEquals(0, rewardBillCount(TAKE_FAILURE_ORDER_ID));
    }

    @Test
    void takeOrderRejectsMissingMemberAndRollsBackCompletion() {
        insertOrder(TAKE_MISSING_MEMBER_ORDER_ID, OrderInfoEnum.PAY_STATUS_1.getValue(),
                OrderInfoEnum.STATUS_0.getValue(), new BigDecimal("5.00"), BigDecimal.ZERO, BigDecimal.ZERO);
        configureTakeOrderLedgerWrites(false);
        jdbc.update("DELETE FROM yshop_user WHERE id = ?", MEMBER_ID);
        AppStoreOrderServiceImpl service = takeService(actualMemberService(mapper));

        ServiceException error = assertThrows(ServiceException.class,
                () -> service.takeOrder(orderCode(TAKE_MISSING_MEMBER_ORDER_ID), MEMBER_ID));

        assertEquals(co.yixiang.yshop.module.member.enums.ErrorCodeConstants.USER_NOT_EXISTS.getCode(),
                error.getCode());
        assertEquals(OrderInfoEnum.STATUS_0.getValue(), orderStatus(TAKE_MISSING_MEMBER_ORDER_ID));
        assertEquals(0, statusLogCount(TAKE_MISSING_MEMBER_ORDER_ID));
        assertEquals(0, rewardBillCount(TAKE_MISSING_MEMBER_ORDER_ID));
    }

    @Test
    void takeOrderRejectsZeroRowIntegralUpdateAndRollsBackCompletion() {
        insertOrder(TAKE_UPDATE_ZERO_ORDER_ID, OrderInfoEnum.PAY_STATUS_1.getValue(),
                OrderInfoEnum.STATUS_0.getValue(), new BigDecimal("5.00"), BigDecimal.ZERO, BigDecimal.ZERO);
        configureTakeOrderLedgerWrites(false);
        AtomicBoolean interleaved = new AtomicBoolean();
        MemberUserMapper racingMapper = (MemberUserMapper) Proxy.newProxyInstance(
                MemberUserMapper.class.getClassLoader(), new Class<?>[]{MemberUserMapper.class},
                (proxy, method, args) -> {
                    if ("update".equals(method.getName()) && interleaved.compareAndSet(false, true)) {
                        jdbc.update("UPDATE yshop_user SET deleted = 1 WHERE id = ?", MEMBER_ID);
                    }
                    try {
                        return method.invoke(mapper, args);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                });
        AppStoreOrderServiceImpl service = takeService(actualMemberService(racingMapper));

        ServiceException error = assertThrows(ServiceException.class,
                () -> service.takeOrder(orderCode(TAKE_UPDATE_ZERO_ORDER_ID), MEMBER_ID));

        assertEquals(co.yixiang.yshop.module.member.enums.ErrorCodeConstants.USER_NOT_EXISTS.getCode(),
                error.getCode());
        assertTrue(interleaved.get());
        assertEquals(OrderInfoEnum.STATUS_0.getValue(), orderStatus(TAKE_UPDATE_ZERO_ORDER_ID));
        assertEquals(0, jdbc.queryForObject("SELECT deleted FROM yshop_user WHERE id = ?", Integer.class, MEMBER_ID));
        assertIntegral("20.00");
        assertEquals(0, statusLogCount(TAKE_UPDATE_ZERO_ORDER_ID));
        assertEquals(0, rewardBillCount(TAKE_UPDATE_ZERO_ORDER_ID));
    }

    @Test
    void refundIntegralRejectsMissingOrderMarkerAndRollsBackIntegralAndBill() {
        configureTakeOrderLedgerWrites(false);
        ReflectionTestUtils.setField(orderService, "userService", actualMemberService(mapper));
        AppStoreOrderQueryVo order = new AppStoreOrderQueryVo();
        order.setUid(MEMBER_ID);
        order.setId(REFUND_MARK_ZERO_ORDER_ID);
        order.setPaid(OrderInfoEnum.PAY_STATUS_0.getValue());
        order.setStatus(OrderInfoEnum.STATUS_0.getValue());
        order.setRefundStatus(OrderInfoEnum.REFUND_STATUS_0.getValue());
        order.setPayIntegral(new BigDecimal("4.00"));
        order.setUseIntegral(BigDecimal.ZERO);
        order.setBackIntegral(BigDecimal.ZERO);

        ServiceException error = assertThrows(ServiceException.class,
                () -> ReflectionTestUtils.invokeMethod(orderService, "regressionIntegral", order, 0));

        assertEquals(ErrorCodeConstants.STORE_ORDER_NOT_EXISTS.getCode(), error.getCode());
        assertIntegral("20.00");
        assertEquals(0, rewardBillCount(REFUND_MARK_ZERO_ORDER_ID));
    }

    private int attemptTakeOrder(AppStoreOrderServiceImpl service, CountDownLatch start) throws Exception {
        start.await();
        try {
            service.takeOrder(orderCode(TAKE_SUCCESS_ORDER_ID), MEMBER_ID);
            return 0;
        } catch (ServiceException error) {
            return error.getCode();
        }
    }

    private static final class DelayedReadOrderService extends AppStoreOrderServiceImpl {
        @Override
        public AppStoreOrderQueryVo getOrderInfo(String unique, Long uid) {
            AppStoreOrderQueryVo snapshot = super.getOrderInfo(unique, uid);
            try {
                Thread.sleep(350);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(interrupted);
            }
            return snapshot;
        }
    }

    @Test
    void adminMoneyAdjustmentPreservesConcurrentDisableAndBalanceAndIntegralChanges() {
        jdbc.update("UPDATE yshop_user SET status = ?, now_money = 10.00, integral = 20.00 WHERE id = ?",
                CommonStatusEnum.ENABLE.getStatus(), MEMBER_ID);

        AtomicBoolean interleaved = new AtomicBoolean();
        Runnable commitConcurrentChange = () -> {
            TransactionTemplate independent = new TransactionTemplate(new JdbcTransactionManager(dataSource));
            independent.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            independent.executeWithoutResult(status -> jdbc.update(
                    "UPDATE yshop_user SET status = ?, now_money = now_money + 7.00, integral = integral + 3.00 WHERE id = ?",
                    CommonStatusEnum.DISABLE.getStatus(), MEMBER_ID));
        };
        MemberUserMapper racingMapper = (MemberUserMapper) Proxy.newProxyInstance(
                MemberUserMapper.class.getClassLoader(), new Class<?>[]{MemberUserMapper.class},
                (proxy, method, args) -> {
                    try {
                        if ("selectById".equals(method.getName()) && interleaved.compareAndSet(false, true)) {
                            Object stale = method.invoke(mapper, args);
                            commitConcurrentChange.run();
                            return stale;
                        }
                        // Commit before the new current locking read. Injecting a same-transaction
                        // write after FOR UPDATE would not model a possible concurrent writer.
                        if ("selectOne".equals(method.getName()) && interleaved.compareAndSet(false, true)) {
                            commitConcurrentChange.run();
                        }
                        return method.invoke(mapper, args);
                    } catch (InvocationTargetException exception) {
                        throw exception.getCause();
                    }
                });

        UserServiceImpl adminService = new UserServiceImpl();
        ReflectionTestUtils.setField(adminService, "userMapper", racingMapper);
        ReflectionTestUtils.setField(adminService, "userBillService", mock(UserBillService.class));
        UserUpdateMoneyReqVO request = new UserUpdateMoneyReqVO();
        request.setId(MEMBER_ID);
        request.setPtype(ShopCommonEnum.ADD_1.getValue());
        request.setMoney("5.00");
        request.setItype(ShopCommonEnum.ADD_1.getValue());
        request.setIntegral("2.00");

        new TransactionTemplate(new JdbcTransactionManager(dataSource))
                .executeWithoutResult(status -> adminService.updateMony(request));

        assertTrue(interleaved.get());
        assertEquals(CommonStatusEnum.DISABLE.getStatus(), jdbc.queryForObject(
                "SELECT status FROM yshop_user WHERE id = ?", Integer.class, MEMBER_ID));
        assertDecimal("now_money", "22.00");
        assertDecimal("integral", "25.00");
    }

    @Test
    void adminMoneyAdjustmentKeepsDebitFloorAtZero() {
        jdbc.update("UPDATE yshop_user SET status = ?, now_money = 10.00, integral = 20.00 WHERE id = ?",
                CommonStatusEnum.ENABLE.getStatus(), MEMBER_ID);
        UserServiceImpl adminService = new UserServiceImpl();
        ReflectionTestUtils.setField(adminService, "userMapper", mapper);
        ReflectionTestUtils.setField(adminService, "userBillService", mock(UserBillService.class));
        UserUpdateMoneyReqVO request = new UserUpdateMoneyReqVO();
        request.setId(MEMBER_ID);
        request.setPtype(0);
        request.setMoney("15.00");
        request.setItype(0);
        request.setIntegral("25.00");

        new TransactionTemplate(new JdbcTransactionManager(dataSource))
                .executeWithoutResult(status -> adminService.updateMony(request));

        assertEquals(CommonStatusEnum.ENABLE.getStatus(), jdbc.queryForObject(
                "SELECT status FROM yshop_user WHERE id = ?", Integer.class, MEMBER_ID));
        assertDecimal("now_money", "0.00");
        assertDecimal("integral", "0.00");
    }

    private static URI validateJdbcUrl(String jdbcUrl) {
        if (jdbcUrl.startsWith("jdbc:h2:mem:")) {
            return null;
        }
        if (!jdbcUrl.startsWith("jdbc:mysql://")) {
            throw new IllegalStateException("Member adjustment tests support only in-memory H2 or verified local MySQL");
        }
        URI target;
        try {
            target = URI.create(jdbcUrl.substring("jdbc:".length()));
        } catch (IllegalArgumentException invalidUrl) {
            throw new IllegalStateException("Member adjustment MySQL URL is invalid", invalidUrl);
        }
        int port = target.getPort();
        String schema = target.getRawPath() == null ? "" : target.getRawPath().replaceFirst("^/", "");
        if (!"mysql".equals(target.getScheme())
                || !"127.0.0.1".equals(target.getHost())
                || target.getRawUserInfo() != null
                || target.getRawFragment() != null
                || port < 49152 || port > 65535 || port == 3306
                || !("127.0.0.1:" + port).equals(target.getRawAuthority())
                || !MYSQL_AUDIT_SCHEMA.equals(schema)) {
            throw new IllegalStateException("MySQL audit URL must use one loopback high port and "
                    + MYSQL_AUDIT_SCHEMA);
        }
        Set<String> allowedOptions = Set.of("usessl", "allowpublickeyretrieval", "servertimezone",
                "connectiontimezone", "characterencoding", "useunicode", "connecttimeout", "sockettimeout");
        String query = target.getRawQuery();
        if (query != null) {
            for (String option : query.split("&")) {
                String key = option.split("=", 2)[0].toLowerCase(Locale.ROOT);
                if (!allowedOptions.contains(key)) {
                    throw new IllegalStateException("MySQL audit URL contains an unsupported connection option");
                }
            }
        }
        return target;
    }

    private static void verifyDatabaseTarget(DataSource source, URI mysqlTarget) throws Exception {
        if (mysqlTarget == null) {
            try (Connection connection = source.getConnection()) {
                if (!connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("h2")) {
                    throw new IllegalStateException("Configured in-memory audit datasource is not H2");
                }
            }
            return;
        }

        String expectedDatadir = normalizedAbsolutePath(System.getProperty(EXPECTED_DATADIR_PROPERTY));
        if (expectedDatadir == null) {
            throw new IllegalStateException(EXPECTED_DATADIR_PROPERTY + " must identify the disposable MySQL datadir");
        }
        String expectedSchema = mysqlTarget.getRawPath().substring(1);
        try (Connection connection = source.getConnection()) {
            if (!connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("mysql")) {
                throw new IllegalStateException("Configured MySQL audit datasource is not MySQL");
            }
            try (Statement statement = connection.createStatement();
                 ResultSet result = statement.executeQuery("SELECT DATABASE(), @@port, @@datadir")) {
                if (!result.next()
                        || !expectedSchema.equals(result.getString(1))
                        || mysqlTarget.getPort() != result.getInt(2)
                        || !expectedDatadir.equals(normalizedAbsolutePath(result.getString(3)))) {
                    throw new IllegalStateException("Connected MySQL target does not match the isolated audit database");
                }
            }
        }
    }

    private static String normalizedAbsolutePath(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            Path path = Path.of(value.trim());
            return path.isAbsolute() ? path.normalize().toString() : null;
        } catch (InvalidPathException exception) {
            return null;
        }
    }

    private void assertDecimal(String column, String expected) {
        assertEquals(0, new BigDecimal(expected).compareTo(jdbc.queryForObject(
                "SELECT " + column + " FROM yshop_user WHERE id = ?", BigDecimal.class, MEMBER_ID)));
    }

    private MemberUserDO staleEnabledMember() {
        MemberUserDO member = new MemberUserDO();
        member.setId(MEMBER_ID);
        member.setStatus(CommonStatusEnum.ENABLE.getStatus());
        member.setIntegral(new BigDecimal("20.00"));
        return member;
    }

    private MemberUserDO currentMember() {
        MemberUserDO member = staleEnabledMember();
        member.setStatus(jdbc.queryForObject("SELECT status FROM yshop_user WHERE id = ?", Integer.class, MEMBER_ID));
        member.setIntegral(jdbc.queryForObject("SELECT integral FROM yshop_user WHERE id = ?", BigDecimal.class, MEMBER_ID));
        return member;
    }

    private void interleaveDisableWithIntegralChange(AtomicBoolean interleaved) {
        doAnswer(invocation -> {
            interleaved.set(true);
            jdbc.update("UPDATE yshop_user SET status = ?, integral = integral + 3.00 WHERE id = ?",
                    CommonStatusEnum.DISABLE.getStatus(), MEMBER_ID);
            return mapper.updateById(invocation.getArgument(0, MemberUserDO.class)) > 0;
        }).when(userService).updateById(any(MemberUserDO.class));

        doAnswer(invocation -> {
            interleaved.set(true);
            jdbc.update("UPDATE yshop_user SET status = ?, integral = integral + 3.00 WHERE id = ?",
                    CommonStatusEnum.DISABLE.getStatus(), MEMBER_ID);
            @SuppressWarnings("unchecked")
            com.baomidou.mybatisplus.core.conditions.Wrapper<MemberUserDO> wrapper =
                    invocation.getArgument(0, com.baomidou.mybatisplus.core.conditions.Wrapper.class);
            return mapper.update(null, wrapper) > 0;
        }).when(userService).update(any(com.baomidou.mybatisplus.core.conditions.Wrapper.class));
    }

    private void assertIntegral(String expectedIntegral) {
        assertEquals(0, new BigDecimal(expectedIntegral).compareTo(jdbc.queryForObject(
                "SELECT integral FROM yshop_user WHERE id = ?", BigDecimal.class, MEMBER_ID)));
    }
}
