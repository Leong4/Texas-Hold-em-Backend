package co.yixiang.yshop.module.order.service.storeorder;

import co.yixiang.yshop.framework.common.enums.ShopCommonEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.framework.tenant.core.context.TenantContextHolder;
import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.coupon.service.couponuser.AppCouponUserService;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.useraddress.AppUserAddressService;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.message.mq.producer.WeixinNoticeProducer;
import co.yixiang.yshop.module.order.controller.admin.storeorder.vo.StoreOrderUpdateReqVO;
import co.yixiang.yshop.module.order.controller.app.order.param.AppOrderParam;
import co.yixiang.yshop.module.order.api.OrderDrinkCardPaymentApi;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.StoreOrderDO;
import co.yixiang.yshop.module.order.dal.mysql.ordercreaterequest.AppOrderCreateRequestMapper;
import co.yixiang.yshop.module.order.dal.mysql.ordernumber.OrderNumberMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.enums.OrderLogEnum;
import co.yixiang.yshop.module.order.enums.ErrorCodeConstants;
import co.yixiang.yshop.module.order.service.storeordercartinfo.StoreOrderCartInfoService;
import co.yixiang.yshop.module.order.service.storeorderstatus.StoreOrderStatusService;
import co.yixiang.yshop.module.pay.service.merchantdetails.MerchantDetailsService;
import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.service.storeproduct.AppStoreProductService;
import co.yixiang.yshop.module.product.service.storeproductattrvalue.StoreProductAttrValueService;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.service.storeshop.AppStoreShopService;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.egzosn.pay.spring.boot.core.PayServiceManager;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Assumptions;
import org.redisson.api.RBlockingDeque;
import org.redisson.api.RDelayedQueue;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.aop.support.AopUtils;

import javax.sql.DataSource;
import java.io.Serializable;
import java.math.BigDecimal;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Invokes the proxied order service against real SQL transactions and unique constraints. */
@Import({AppStoreOrderServiceImpl.class, AppOrderCreateIdempotencyIntegrationTest.Config.class})
@TestPropertySource(properties = {
        "spring.datasource.url=${order.create.audit.jdbc-url:jdbc:h2:mem:ordercreate;MODE=MYSQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1;}",
        "spring.datasource.driver-class-name=${order.create.audit.driver-class-name:org.h2.Driver}",
        "spring.datasource.username=${order.create.audit.jdbc-user:sa}",
        "spring.sql.init.mode=never",
        "yshop.info.base-package=co.yixiang.yshop.module.order",
        "yshop.tenant.enable=false"
})
@Sql(scripts = "/sql/clean.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class AppOrderCreateIdempotencyIntegrationTest extends BaseDbUnitTest {

    @org.springframework.boot.test.context.TestConfiguration
    static class Config {
        @org.springframework.context.annotation.Bean
        AuditDatabaseGuard auditDatabaseGuard(DataSource source) throws Exception {
            return verifyAuditDatabaseTarget(source);
        }

        @org.springframework.context.annotation.Bean
        JdbcTemplate jdbcTemplate(DataSource source, AuditDatabaseGuard guard) {
            return new JdbcTemplate(source);
        }
    }

    private static final class AuditDatabaseGuard {
        private final boolean mysql;

        private AuditDatabaseGuard(boolean mysql) {
            this.mysql = mysql;
        }
    }

    private static AuditDatabaseGuard verifyAuditDatabaseTarget(DataSource source) throws Exception {
        if (!(source instanceof HikariDataSource hikari)) {
            throw new IllegalStateException("Order create audit tests require a verifiable JDBC datasource");
        }
        String url = hikari.getJdbcUrl().toLowerCase(Locale.ROOT);
        if (url.startsWith("jdbc:h2:")) {
            if (!url.startsWith("jdbc:h2:mem:")) {
                throw new IllegalStateException("Order create audit tests require an in-memory H2 database");
            }
            try (Connection connection = source.getConnection()) {
                String product = connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT);
                if (!product.contains("h2")) {
                    throw new IllegalStateException("Configured in-memory audit datasource is not H2");
                }
                return new AuditDatabaseGuard(false);
            }
        }
        if (url.startsWith("jdbc:mysql:")) {
            String expected = normalizedAbsolutePath(System.getProperty("order.create.audit.expected-datadir"));
            if (expected == null) {
                throw new IllegalStateException("MySQL order create audit tests require order.create.audit.expected-datadir");
            }
            try (Connection connection = source.getConnection()) {
                String product = connection.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT);
                if (!product.contains("mysql")) {
                    throw new IllegalStateException("Configured MySQL audit datasource is not MySQL");
                }
                String actual;
                try (Statement statement = connection.createStatement();
                     ResultSet result = statement.executeQuery("SELECT @@datadir")) {
                    if (!result.next()) {
                        throw new IllegalStateException("Could not verify the isolated MySQL datadir");
                    }
                    actual = normalizedAbsolutePath(result.getString(1));
                }
                if (actual == null || !expected.equals(actual)) {
                    throw new IllegalStateException("Configured MySQL datadir does not match the isolated test database");
                }
                return new AuditDatabaseGuard(true);
            }
        }
        throw new IllegalStateException("Order create audit tests support only in-memory H2 or verified isolated MySQL");
    }

    private static String normalizedAbsolutePath(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            Path path = Path.of(value.trim());
            if (!path.isAbsolute()) {
                return null;
            }
            return path.normalize().toString();
        } catch (InvalidPathException exception) {
            return null;
        }
    }

    private static final long UID = 71L;
    private static final String REQUEST_ID = "create-request-0123456789abcdef01234567";

    @Autowired
    private AppStoreOrderService service;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private StoreOrderMapper storeOrderMapper;
    @Autowired
    private OrderNumberMapper orderNumberMapper;
    @Autowired
    private AppOrderCreateRequestMapper createRequestMapper;

    @Autowired
    private AuditDatabaseGuard auditDatabaseGuard;

    @MockitoBean private AppUserAddressService appUserAddressService;
    @MockitoBean private MemberUserService userService;
    @MockitoBean private AppStoreProductService appStoreProductService;
    @MockitoBean private StoreOrderCartInfoService storeOrderCartInfoService;
    @MockitoBean private StoreOrderStatusService storeOrderStatusService;
    @MockitoBean private UserBillService billService;
    @MockitoBean private PayServiceManager payServiceManager;
    @MockitoBean private WeixinNoticeProducer weixinNoticeProducer;
    @MockitoBean private RedissonClient redissonClient;
    @MockitoBean private StoreProductAttrValueService storeProductAttrValueService;
    @MockitoBean private AppStoreShopService appStoreShopService;
    @MockitoBean private AppCouponUserService appCouponUserService;
    @MockitoBean private AsyncStoreOrderService asyncStoreOrderService;
    @MockitoBean private MerchantDetailsService merchantDetailsService;
    @MockitoBean private WechatV3Gateway wechatV3Gateway;
    @MockitoBean private OrderDrinkCardPaymentApi drinkCardPaymentApi;
    @MockitoBean private RLock lock;
    @MockitoBean private RBlockingDeque<Object> orderQueue;
    @MockitoBean private RDelayedQueue<Object> delayedQueue;

    private boolean mysql;

    @BeforeEach
    void setUpSchemaAndCollaborators() throws Exception {
        mysql = auditDatabaseGuard.mysql;
        String identity = mysql
                ? "BIGINT NOT NULL AUTO_INCREMENT"
                : "BIGINT NOT NULL GENERATED BY DEFAULT AS IDENTITY";
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_order_create_request ("
                + "id " + identity + " PRIMARY KEY, tenant_id BIGINT NOT NULL, uid BIGINT NOT NULL,"
                + "request_id VARCHAR(64) NOT NULL, intent_hash CHAR(64) NOT NULL, order_id VARCHAR(32),"
                + "CONSTRAINT uk_order_create_scope UNIQUE (tenant_id, uid, request_id))");
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_order_number ("
                + "id " + identity + " PRIMARY KEY, order_id VARCHAR(32) NOT NULL)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_store_order ("
                + "id " + identity + " PRIMARY KEY, order_id VARCHAR(32) NOT NULL, extend_order_id VARCHAR(32), uid BIGINT NOT NULL,"
                + "real_name VARCHAR(32) NOT NULL DEFAULT '', user_phone VARCHAR(18) NOT NULL DEFAULT '',"
                + "user_address VARCHAR(100) NOT NULL DEFAULT '', cart_id VARCHAR(256) NOT NULL DEFAULT '',"
                + "freight_price DECIMAL(8,2) NOT NULL DEFAULT 0, total_num INT NOT NULL DEFAULT 0,"
                + "total_price DECIMAL(8,2) NOT NULL DEFAULT 0, total_postage DECIMAL(8,2) NOT NULL DEFAULT 0,"
                + "pay_price DECIMAL(12,2) NOT NULL DEFAULT 0, pay_postage DECIMAL(8,2) NOT NULL DEFAULT 0,"
                + "deduction_price DECIMAL(8,2) NOT NULL DEFAULT 0, coupon_id INT NOT NULL DEFAULT 0,"
                + "coupon_price DECIMAL(8,2) NOT NULL DEFAULT 0, discount_type TINYINT NULL,"
                + "paid TINYINT NOT NULL DEFAULT 0,"
                + "pay_time DATETIME(3), pay_type VARCHAR(32) NOT NULL DEFAULT '', pay_asset VARCHAR(16) NOT NULL DEFAULT 'CASH',"
                + "drink_card_tenths_payable BIGINT, drink_card_shop_id BIGINT,"
                + "order_type VARCHAR(32), status TINYINT NOT NULL DEFAULT 0,"
                + "refund_status TINYINT NOT NULL DEFAULT 0, refund_reason_wap_img VARCHAR(512),"
                + "refund_reason_wap_explain VARCHAR(512), refund_reason_time TIMESTAMP, refund_reason_wap VARCHAR(512),"
                + "refund_reason VARCHAR(512), refund_price DECIMAL(8,2) NOT NULL DEFAULT 0, refunded_fen BIGINT NOT NULL DEFAULT 0,"
                + "delivery_sn VARCHAR(64), delivery_name VARCHAR(64), delivery_type VARCHAR(32),"
                + "delivery_id VARCHAR(64), delivery_time TIMESTAMP,"
                + "gain_integral DECIMAL(8,2) NOT NULL DEFAULT 0, use_integral DECIMAL(8,2) NOT NULL DEFAULT 0,"
                + "pay_integral DECIMAL(8,2) NOT NULL DEFAULT 0, back_integral DECIMAL(8,2) NOT NULL DEFAULT 0,"
                + "mark VARCHAR(512) NOT NULL DEFAULT '', `unique` VARCHAR(64), remark VARCHAR(512),"
                + "mer_id INT, combination_id BIGINT, pink_id BIGINT, cost DECIMAL(8,2) NOT NULL DEFAULT 0,"
                + "seckill_id BIGINT, bargain_id INT, verify_code VARCHAR(64), store_id INT,"
                + "shipping_type TINYINT NOT NULL DEFAULT 1, is_channel TINYINT, is_system_del TINYINT NOT NULL DEFAULT 0,"
                + "shop_id BIGINT, shop_name VARCHAR(100), get_time TIMESTAMP, number_id BIGINT,"
                + "out_trade_no VARCHAR(64),"
                + "create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                + "update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP, creator VARCHAR(64), updater VARCHAR(64),"
                + "deleted BOOLEAN NOT NULL DEFAULT FALSE, cancel_status TINYINT NOT NULL DEFAULT 0,"
                + " CONSTRAINT uk_order_uid UNIQUE (order_id, uid))");
        jdbc.execute("CREATE TABLE IF NOT EXISTS order_create_test_stock (product_id BIGINT PRIMARY KEY, qty INT NOT NULL)");
        jdbc.update("DELETE FROM order_create_test_stock");
        jdbc.update("INSERT INTO order_create_test_stock(product_id, qty) VALUES (1, 10)");

        TenantContextHolder.clear();
        org.springframework.test.util.ReflectionTestUtils.setField(
                (Object) org.springframework.test.util.AopTestUtils.getUltimateTargetObject(service), "tenantEnabled", false);
        when(appStoreShopService.getById(12L)).thenReturn(activeShop());
        when(appStoreProductService.getById(any(Serializable.class))).thenReturn(activeProduct());
        when(storeProductAttrValueService.getOne(any(Wrapper.class))).thenReturn(activeSku());
        when(drinkCardPaymentApi.resolveBarShopId(12L, UID)).thenReturn(1001L);
        when(redissonClient.getLock(anyString())).thenReturn(lock);
        when(lock.tryLock()).thenReturn(true);
        when(redissonClient.getBlockingDeque(anyString())).thenReturn(orderQueue);
        when(redissonClient.getDelayedQueue(orderQueue)).thenReturn(delayedQueue);
        doAnswer(invocation -> {
            jdbc.update("UPDATE order_create_test_stock SET qty = qty - ? WHERE product_id = ?",
                    new Object[] { invocation.getArgument(0), invocation.getArgument(1) });
            return null;
        })
                .when(appStoreProductService).decProductStock(anyInt(), any(), anyString(), any(), anyString());
    }

    @AfterEach
    void clearTenantContext() {
        TenantContextHolder.clear();
        org.springframework.test.util.ReflectionTestUtils.setField(
                (Object) org.springframework.test.util.AopTestUtils.getUltimateTargetObject(service), "tenantEnabled", false);
    }

    @Test
    void identicalRequestReturnsOneOrderAndDoesNotRepeatTransactionalEffects() {
        assertTrue(AopUtils.isAopProxy(service));
        Map<String, Object> first = service.createOrder(UID, order(REQUEST_ID));
        Map<String, Object> replay = service.createOrder(UID, order(REQUEST_ID));

        String orderId = (String) first.get("orderId");
        assertEquals(orderId, replay.get("orderId"));
        assertEquals(1, first.get("creationConfirmationVersion"));
        assertEquals(1, replay.get("creationConfirmationVersion"));
        assertEquals(1, count("yshop_store_order"));
        assertEquals(1, count("yshop_order_number"));
        assertEquals(1, count("yshop_order_create_request"));
        assertEquals(1, stockDecrementCalls());
        assertEquals(9, stockQuantity());
        assertEquals(Map.of("creationConfirmationVersion", 1, "drinkCardPaymentVersion", 1,
                        "state", "CREATED", "orderId", orderId), service.getCreateStatus(UID, REQUEST_ID));
        assertEquals("NOT_FOUND", service.getCreateStatus(UID + 1, REQUEST_ID).get("state"));
    }

    @Test
    void sameRequestIdWithDifferentNormalizedIntentIsRejectedBeforeSecondCreate() {
        String orderId = (String) service.createOrder(UID, order(REQUEST_ID)).get("orderId");
        AppOrderParam changed = order(REQUEST_ID);
        changed.setRemark("a different intent");

        ServiceException error = assertThrows(ServiceException.class, () -> service.createOrder(UID, changed));

        assertEquals(ErrorCodeConstants.ORDER_CREATE_REQUEST_CONFLICT.getCode(), error.getCode());
        assertEquals(orderId, service.getCreateStatus(UID, REQUEST_ID).get("orderId"));
        assertEquals(1, count("yshop_store_order"));
        assertEquals(1, stockDecrementCalls());
        assertEquals(9, stockQuantity());
    }

    @Test
    void failureAfterStockChangeRollsBackClaimOrderAndStockThenSameRequestCanRetry() {
        AtomicInteger statusCalls = new AtomicInteger();
        doAnswer(invocation -> {
            if (statusCalls.getAndIncrement() == 0) {
                throw new IllegalStateException("synthetic status write failure");
            }
            return null;
        }).when(storeOrderStatusService).create(anyLong(), anyLong(), anyString(), anyString());

        assertThrows(IllegalStateException.class, () -> service.createOrder(UID, order(REQUEST_ID)));
        assertEquals(0, count("yshop_store_order"));
        assertEquals(0, count("yshop_order_number"));
        assertEquals(0, count("yshop_order_create_request"));
        assertEquals(1, stockDecrementCalls()); // invocation occurred but its SQL was rolled back
        assertEquals(10, stockQuantity());

        String orderId = (String) service.createOrder(UID, order(REQUEST_ID)).get("orderId");
        String replayId = (String) service.createOrder(UID, order(REQUEST_ID)).get("orderId");
        assertEquals(orderId, replayId);
        assertEquals(1, count("yshop_store_order"));
        assertEquals(1, count("yshop_order_create_request"));
        assertEquals(9, stockQuantity());
        assertEquals(2, stockDecrementCalls()); // failed attempt rolled back; replay did no additional write
    }

    @Test
    void ordinaryAdminUpdateCannotOverwriteConcurrentPaymentCallbackFacts() {
        long id = 980001L;
        String orderId = "payment-facts-race-980001";
        LocalDateTime oldPayTime = LocalDateTime.of(2026, 11, 2, 11, 0);
        LocalDateTime callbackPayTime = LocalDateTime.of(2026, 11, 3, 10, 30);
        jdbc.update("DELETE FROM yshop_store_order WHERE id=? OR order_id=?", id, orderId);
        jdbc.update("INSERT INTO yshop_store_order"
                        + " (id, order_id, uid, pay_price, paid, pay_time, pay_type, pay_asset, status,"
                        + " refund_status, is_system_del, remark, out_trade_no)"
                        + " VALUES (?, ?, ?, ?, 0, ?, '', 'CASH', 0, 0, 0, 'before update', 'WV3:synthetic-trade')",
                id, orderId, UID, new BigDecimal("10.00"), oldPayTime);

        StoreOrderMapper callbackRaceMapper = mock(StoreOrderMapper.class,
                org.mockito.AdditionalAnswers.delegatesTo(storeOrderMapper));
        doAnswer(invocation -> {
            // Simulate an authorized payment callback committing after selectById and before updateById.
            jdbc.update("UPDATE yshop_store_order SET paid=1, pay_type='weixin', pay_price=?, pay_time=? WHERE id=?",
                    new BigDecimal("8.00"), callbackPayTime, id);
            return storeOrderMapper.updateById(invocation.<StoreOrderDO>getArgument(0));
        }).when(callbackRaceMapper).updateById(any(StoreOrderDO.class));
        StoreOrderServiceImpl adminService = new StoreOrderServiceImpl();
        org.springframework.test.util.ReflectionTestUtils.setField(adminService, "storeOrderMapper", callbackRaceMapper);

        StoreOrderUpdateReqVO request = new StoreOrderUpdateReqVO();
        request.setId(id);
        request.setUpdateType("修改订单");
        request.setRemark("after update");
        request.setPaid(0);
        request.setPayType("");
        request.setPayPrice(new BigDecimal("10.00"));
        request.setPayTime(oldPayTime);
        adminService.updateStoreOrder(request);

        assertEquals(1, jdbc.queryForObject("SELECT paid FROM yshop_store_order WHERE id=?", Integer.class, id));
        assertEquals("weixin", jdbc.queryForObject("SELECT pay_type FROM yshop_store_order WHERE id=?", String.class, id));
        assertEquals(new BigDecimal("8.00"), jdbc.queryForObject(
                "SELECT pay_price FROM yshop_store_order WHERE id=?", BigDecimal.class, id));
        assertEquals(callbackPayTime, jdbc.queryForObject(
                "SELECT pay_time FROM yshop_store_order WHERE id=?", LocalDateTime.class, id));
        assertEquals("after update", jdbc.queryForObject(
                "SELECT remark FROM yshop_store_order WHERE id=?", String.class, id));
    }

    @Test
    void requestIdentityIsScopedByAuthenticatedUserAndCurrentTenant() {
        var target = org.springframework.test.util.AopTestUtils.getUltimateTargetObject(service);
        org.springframework.test.util.ReflectionTestUtils.setField(target, "tenantEnabled", true);
        TenantContextHolder.setTenantId(101L);
        String tenantOneOrder = (String) service.createOrder(UID, order(REQUEST_ID)).get("orderId");
        String otherUserOrder = (String) service.createOrder(UID + 1, order(REQUEST_ID)).get("orderId");
        TenantContextHolder.setTenantId(202L);
        String otherTenantOrder = (String) service.createOrder(UID, order(REQUEST_ID)).get("orderId");

        assertNotEquals(tenantOneOrder, otherUserOrder);
        assertNotEquals(tenantOneOrder, otherTenantOrder);
        assertEquals(3, count("yshop_store_order"));
        assertEquals(3, count("yshop_order_create_request"));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_order_create_request WHERE tenant_id=101 AND uid=?", Integer.class, UID));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_order_create_request WHERE tenant_id=101 AND uid=?", Integer.class, UID + 1));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_order_create_request WHERE tenant_id=202 AND uid=?", Integer.class, UID));
    }

    @Test
    void disabledTenancyUsesOneGlobalNamespaceEvenWithResidualTenantContext() {
        TenantContextHolder.setTenantId(101L);
        String first = (String) service.createOrder(UID, order(REQUEST_ID)).get("orderId");
        TenantContextHolder.setTenantId(202L);
        assertEquals(first, service.createOrder(UID, order(REQUEST_ID)).get("orderId"));
        assertEquals(1, count("yshop_order_create_request"));
        assertEquals(0L, jdbc.queryForObject("SELECT tenant_id FROM yshop_order_create_request", Long.class));
    }

    @Test
    void enabledTenancyNeverFallsBackToTheGlobalNamespaceWithoutContext() {
        org.springframework.test.util.ReflectionTestUtils.setField(
                (Object) org.springframework.test.util.AopTestUtils.getUltimateTargetObject(service), "tenantEnabled", true);
        assertThrows(ServiceException.class, () -> service.createOrder(UID, order(REQUEST_ID)));
        assertThrows(ServiceException.class, () -> service.getCreateStatus(UID, REQUEST_ID));
        assertEquals(0, count("yshop_order_create_request"));
        assertEquals(10, stockQuantity());
    }

    @Test
    void replayUsesFrozenOrderAfterProductAvailabilityAndPriceChange() {
        String first = (String) service.createOrder(UID, order(REQUEST_ID)).get("orderId");
        when(appStoreProductService.getById(any(Serializable.class))).thenReturn(null);
        AppOrderParam normalized = order(REQUEST_ID);
        normalized.setShopId("012"); normalized.setProductId(List.of("01"));
        normalized.setNumber(List.of("01")); normalized.setSpec(List.of("size,large"));
        assertEquals(first, service.createOrder(UID, normalized).get("orderId"));
        assertEquals(1, stockDecrementCalls());
        assertEquals(new BigDecimal("2.00"), jdbc.queryForObject("SELECT pay_price FROM yshop_store_order", BigDecimal.class));
    }

    @Test
    void cashHashRemainsCompatibleAndDrinkCardCreateOnlyFreezesTheConfirmedSnapshot() {
        String cashRequestId = "cash-request-0123456789abcdef01234567";
        service.createOrder(UID, order(cashRequestId));
        String cashHash = jdbc.queryForObject("SELECT intent_hash FROM yshop_order_create_request WHERE request_id=?",
                String.class, cashRequestId);
        assertEquals("4ca2619c557900c91e64a765171d56007bc7b91c34b79bc197d10e532681f407", cashHash);

        String cardRequestId = "card-request-0123456789abcdef01234567";
        AppOrderParam card = order(cardRequestId);
        card.setPayAsset("DRINK_CARD");
        when(storeProductAttrValueService.getOne(any(Wrapper.class))).thenReturn(activeSkuWithCardPrice(3));
        String cardOrderId = (String) service.createOrder(UID, card).get("orderId");

        StoreOrderDO frozen = storeOrderMapper.selectOne(
                com.baomidou.mybatisplus.core.toolkit.Wrappers.<StoreOrderDO>lambdaQuery()
                        .eq(StoreOrderDO::getOrderId, cardOrderId));
        assertEquals("DRINK_CARD", frozen.getPayAsset());
        assertEquals(3L, frozen.getDrinkCardTenthsPayable());
        assertEquals(1001L, frozen.getDrinkCardShopId());
        assertEquals(0, frozen.getPayPrice().compareTo(BigDecimal.ZERO));
        assertEquals(1, service.getCreateStatus(UID, cardRequestId).get("drinkCardPaymentVersion"));
        String cardHash = jdbc.queryForObject("SELECT intent_hash FROM yshop_order_create_request WHERE request_id=?",
                String.class, cardRequestId);
        assertNotEquals(cashHash, cardHash);
        verify(drinkCardPaymentApi, never()).consume(any(), any(), any(), anyLong(), any());
    }

    @Test
    void concurrentMySqlRequestsCreateAtMostOneOrderAndCanRecoverAfterExplicitRetry() throws Exception {
        Assumptions.assumeTrue(mysql, "The unique-key concurrency check runs against the dedicated temporary MySQL harness.");
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Map<String, Object>>> results = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                results.add(workers.submit(() -> {
                    start.await();
                    return service.createOrder(UID, order(REQUEST_ID));
                }));
            }
            start.countDown();

            String createdOrderId = null;
            int retryableLosers = 0;
            for (Future<Map<String, Object>> result : results) {
                try {
                    String returnedOrderId = (String) result.get(20, TimeUnit.SECONDS).get("orderId");
                    if (createdOrderId == null) createdOrderId = returnedOrderId;
                    else assertEquals(createdOrderId, returnedOrderId);
                } catch (ExecutionException ex) {
                    Throwable cause = ex.getCause();
                    assertInstanceOf(ServiceException.class, cause);
                    assertEquals(ErrorCodeConstants.ORDER_CREATE_RETRY.getCode(), ((ServiceException) cause).getCode());
                    retryableLosers++;
                }
            }

            assertNotNull(createdOrderId);
            assertTrue(retryableLosers <= 1);
            assertEquals(createdOrderId, service.createOrder(UID, order(REQUEST_ID)).get("orderId"));
            assertEquals(1, count("yshop_store_order"));
            assertEquals(1, count("yshop_order_number"));
            assertEquals(1, count("yshop_order_create_request"));
            assertEquals(1, stockDecrementCalls());
            assertEquals(9, stockQuantity());
        } finally {
            workers.shutdownNow();
        }
    }

    private AppOrderParam order(String requestId) {
        AppOrderParam param = new AppOrderParam();
        param.setRequestId(requestId);
        param.setShopId("12");
        param.setOrderType(OrderLogEnum.ORDER_TAKE_IN.getValue());
        param.setGettime(0);
        param.setProductId(List.of("1"));
        param.setNumber(List.of("1"));
        param.setSpec(List.of("size|large"));
        param.setPayType("yue");
        return param;
    }

    private static StoreShopDO activeShop() {
        StoreShopDO shop = new StoreShopDO();
        shop.setId(12L);
        shop.setStatus(ShopCommonEnum.IS_STATUS_1.getValue());
        shop.setDeliveryPrice(BigDecimal.ZERO);
        return shop;
    }

    private static StoreProductDO activeProduct() {
        StoreProductDO product = new StoreProductDO();
        product.setId(1L);
        product.setShopId(12);
        product.setIsShow(ShopCommonEnum.SHOW_1.getValue());
        product.setGiveIntegral(BigDecimal.ZERO);
        return product;
    }

    private static StoreProductAttrValueDO activeSku() {
        StoreProductAttrValueDO sku = new StoreProductAttrValueDO();
        sku.setProductId(1L);
        sku.setSku("size,large");
        sku.setPrice(new BigDecimal("2.00"));
        return sku;
    }

    private static StoreProductAttrValueDO activeSkuWithCardPrice(int tenths) {
        StoreProductAttrValueDO sku = activeSku();
        sku.setDrinkCardPriceTenths(tenths);
        return sku;
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
    }

    private int stockQuantity() {
        return jdbc.queryForObject("SELECT qty FROM order_create_test_stock WHERE product_id=1", Integer.class);
    }

    private int stockDecrementCalls() {
        return (int) mockingDetails(appStoreProductService).getInvocations().stream()
                .filter(call -> call.getMethod().getName().equals("decProductStock")).count();
    }
}
