package co.yixiang.yshop.module.coupon.service.couponuser;

import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo.CouponUserIssueReqVO;
import co.yixiang.yshop.module.coupon.controller.admin.couponuser.vo.CouponUserIssueRespVO;
import co.yixiang.yshop.module.coupon.dal.dataobject.coupon.CouponDO;
import co.yixiang.yshop.module.coupon.dal.mysql.coupon.CouponMapper;
import co.yixiang.yshop.module.coupon.dal.mysql.couponuser.CouponUserMapper;
import co.yixiang.yshop.module.coupon.service.scope.CouponShopScope;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import co.yixiang.yshop.module.store.dal.dataobject.storeshop.StoreShopDO;
import co.yixiang.yshop.module.store.dal.mysql.storeshop.StoreShopMapper;
import com.baomidou.mybatisplus.annotation.DbType;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.config.GlobalConfig;
import com.baomidou.mybatisplus.core.toolkit.GlobalConfigUtils;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.PaginationInnerInterceptor;
import com.baomidou.mybatisplus.spring.MybatisSqlSessionFactoryBean;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.TransactionDefinition;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.net.URI;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.sql.DataSource;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Actual H2/MyBatis proof that the app and staff issue paths serialize on the coupon row. */
class CouponIssuanceDatabaseTest {
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private DataSource dataSource;
    private CouponMapper couponMapper;
    private CouponUserMapper couponUserMapper;
    private CouponUserServiceImpl service;
    private StoreShopMapper storeShopMapper;
    private MemberUserApi memberApi;
    private CouponShopScope shopScope;
    private boolean mysql;

    @BeforeEach void setUp() throws Exception {
        String configuredAuditUrl = System.getProperty("coupon.audit.jdbc-url");
        String auditUrl = configuredAuditUrl == null || configuredAuditUrl.isBlank()
                ? null
                : requireDisposableAuditUrl(configuredAuditUrl,
                        System.getProperty("coupon.audit.allow-disposable"));
        mysql = auditUrl != null;
        if (mysql) {
            dataSource = new DriverManagerDataSource(auditUrl,
                    System.getProperty("coupon.audit.jdbc-user", "root"),
                    System.getProperty("coupon.audit.jdbc-password", ""));
        } else {
            var h2 = new JdbcDataSource();
            h2.setURL("jdbc:h2:mem:coupon_issue_" + UUID.randomUUID().toString().replace("-", "")
                    + ";MODE=MYSQL;NON_KEYWORDS=VALUE;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1;LOCK_TIMEOUT=5000");
            dataSource = h2;
        }
        jdbc = new JdbcTemplate(dataSource);
        createSchema(mysql);

        var config = new MybatisConfiguration();
        config.setMapUnderscoreToCamelCase(true);
        var global = new GlobalConfig();
        global.setDbConfig(new GlobalConfig.DbConfig().setIdType(IdType.AUTO)
                .setLogicDeleteField("deleted").setLogicDeleteValue("1").setLogicNotDeleteValue("0"));
        GlobalConfigUtils.setGlobalConfig(config, global);
        config.addMapper(CouponMapper.class);
        config.addMapper(CouponUserMapper.class);
        var interceptor = new MybatisPlusInterceptor();
        interceptor.addInnerInterceptor(new PaginationInnerInterceptor(mysql ? DbType.MYSQL : DbType.H2));
        config.addInterceptor(interceptor);
        var factory = new MybatisSqlSessionFactoryBean();
        factory.setDataSource(dataSource);
        factory.setConfiguration(config);
        factory.setGlobalConfig(global);
        factory.afterPropertiesSet();
        var sessions = new SqlSessionTemplate(factory.getObject());
        couponMapper = sessions.getMapper(CouponMapper.class);
        couponUserMapper = sessions.getMapper(CouponUserMapper.class);

        tx = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        if (mysql) tx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        storeShopMapper = mock(StoreShopMapper.class);
        var shop = new StoreShopDO(); shop.setId(2L); shop.setName("River Shop");
        when(storeShopMapper.selectById(2L)).thenReturn(shop);
        memberApi = mock(MemberUserApi.class);
        var member = new MemberUserRespDTO(); member.setId(33L); member.setTenantId(7L); member.setStatus(0);
        when(memberApi.getUser(33L)).thenReturn(member);
        shopScope = mock(CouponShopScope.class);
        when(shopScope.requireAuthorizedMallShop(2L)).thenReturn(2L);
        when(shopScope.templateAppliesTo("0", 2L, true)).thenReturn(true);
        service = new CouponUserServiceImpl();
        ReflectionTestUtils.setField(service, "userMapper", couponUserMapper);
        ReflectionTestUtils.setField(service, "couponMapper", couponMapper);
        ReflectionTestUtils.setField(service, "storeShopMapper", storeShopMapper);
        ReflectionTestUtils.setField(service, "memberUserApi", memberApi);
        ReflectionTestUtils.setField(service, "shopScope", shopScope);
        insertCoupon(8L, 0);
        insertCoupon(9L, 0);
    }

    /**
     * The opt-in MySQL path drops and recreates tables. Admit only a deliberately marked,
     * local disposable schema on one high, non-default port; do not allow Connector/J
     * query options or alternate/multiple hosts to redirect that destructive test.
     */
    static String requireDisposableAuditUrl(String jdbcUrl, String allowDisposable) {
        if (!"true".equals(allowDisposable)) {
            throw new IllegalArgumentException("coupon.audit.allow-disposable=true is required");
        }
        if (jdbcUrl == null || !jdbcUrl.startsWith("jdbc:mysql://")) {
            throw new IllegalArgumentException("coupon.audit.jdbc-url must target one local disposable MySQL schema");
        }

        URI target;
        try {
            target = URI.create(jdbcUrl.substring("jdbc:".length()));
        } catch (IllegalArgumentException invalidUrl) {
            throw new IllegalArgumentException("coupon.audit.jdbc-url is invalid", invalidUrl);
        }
        int port = target.getPort();
        if (!"mysql".equals(target.getScheme())
                || !"127.0.0.1".equals(target.getHost())
                || target.getRawUserInfo() != null
                || port < 49152 || port > 65535 || port == 3306
                || !("127.0.0.1:" + port).equals(target.getRawAuthority())
                || !"/coupon_audit".equals(target.getRawPath())
                || target.getRawQuery() != null
                || target.getRawFragment() != null) {
            throw new IllegalArgumentException(
                    "coupon.audit.jdbc-url must be jdbc:mysql://127.0.0.1:<ephemeral-port>/coupon_audit without options");
        }
        return jdbcUrl;
    }

    @AfterEach void tearDown() {
        if (jdbc == null) return;
        if (mysql) {
            jdbc.execute("DROP TABLE IF EXISTS yshop_coupon_user");
            jdbc.execute("DROP TABLE IF EXISTS yshop_coupon");
        } else {
            jdbc.execute("DROP ALL OBJECTS");
        }
    }

    @Test void concurrentManualIssuesReturnOneReceiptAndOneIdempotentReplay() throws Exception {
        CountDownLatch firstAtReceiptCheck = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        AtomicBoolean delayFirst = new AtomicBoolean(true);
        CouponUserMapper delayedMapper = (CouponUserMapper) Proxy.newProxyInstance(
                CouponUserMapper.class.getClassLoader(), new Class<?>[]{CouponUserMapper.class}, (proxy, method, args) -> {
                    if ("selectIssueReceipts".equals(method.getName()) && delayFirst.compareAndSet(true, false)) {
                        firstAtReceiptCheck.countDown();
                        if (!releaseFirst.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("test release timeout");
                    }
                    try {
                        return method.invoke(couponUserMapper, args);
                    } catch (InvocationTargetException ex) {
                        throw ex.getCause();
                    }
                });
        ReflectionTestUtils.setField(service, "userMapper", delayedMapper);

        var pool = Executors.newFixedThreadPool(2);
        try {
            var first = pool.submit(() -> issueInThread(8L));
            assertTrue(firstAtReceiptCheck.await(3, TimeUnit.SECONDS), "first transaction must hold the coupon row lock");
            var second = pool.submit(() -> issueInThread(8L, true, secondStarted));
            assertTrue(secondStarted.await(2, TimeUnit.SECONDS));
            assertFalse(second.isDone(), "second issue must wait for the shared coupon row lock");
            releaseFirst.countDown();
            var one = first.get(5, TimeUnit.SECONDS);
            var two = second.get(5, TimeUnit.SECONDS);
            assertNotEquals(one.alreadyReceived(), two.alreadyReceived());
            assertEquals(one.id(), two.id());
        } finally {
            releaseFirst.countDown();
            pool.shutdownNow();
        }
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_coupon_user", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT receive FROM yshop_coupon WHERE id=8", Integer.class));
    }

    @Test void receiptInsertRollsBackWhenLockedTemplateCounterCannotAdvance() {
        jdbc.execute("ALTER TABLE yshop_coupon ADD CONSTRAINT no_issue_for_nine CHECK (id <> 9 OR receive = 0)");
        assertThrows(RuntimeException.class, () -> issueInThread(9L));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_coupon_user WHERE coupon_id=9", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT receive FROM yshop_coupon WHERE id=9", Integer.class));
    }

    private CouponUserIssueRespVO issueInThread(Long couponId) {
        return issueInThread(couponId, false, null);
    }

    private CouponUserIssueRespVO issueInThread(Long couponId, boolean establishReceiptSnapshot,
                                                CountDownLatch started) {
        try (var auth = mockStatic(SecurityFrameworkUtils.class)) {
            auth.when(SecurityFrameworkUtils::getLoginUser).thenReturn(admin());
            return tx.execute(status -> {
                if (establishReceiptSnapshot) {
                    // Under InnoDB REPEATABLE_READ this creates a consistent-read snapshot
                    // before the following coupon FOR UPDATE can wait behind another issuer.
                    jdbc.queryForObject("SELECT COUNT(*) FROM yshop_coupon_user WHERE user_id=33 AND coupon_id=?",
                            Integer.class, couponId.intValue());
                    if (started != null) started.countDown();
                }
                return service.issue(request(couponId));
            });
        }
    }

    private void createSchema(boolean mysql) {
        if (mysql) {
            jdbc.execute("DROP TABLE IF EXISTS yshop_coupon_user");
            jdbc.execute("DROP TABLE IF EXISTS yshop_coupon");
        }
        jdbc.execute("CREATE TABLE yshop_coupon (id BIGINT PRIMARY KEY, shop_id VARCHAR(128), shop_name VARCHAR(128), "
                + "title VARCHAR(128), is_switch INT, least DECIMAL(12,2), value DECIMAL(12,2), start_time TIMESTAMP, "
                + "end_time TIMESTAMP, weigh INT, type INT, exchange_code VARCHAR(128), receive INT, distribute INT, "
                + "score INT, instructions VARCHAR(255), image VARCHAR(255), `limit` INT, create_time TIMESTAMP, "
                + "update_time TIMESTAMP, creator VARCHAR(64), updater VARCHAR(64), deleted TINYINT DEFAULT 0, "
                // 与 sql/coupon-discount-20261110.sql 迁移保持一致（JSON 列在 H2 下以 VARCHAR 承载）。
                + "discount_type TINYINT DEFAULT 0, discount_percent INT, max_discount_fen INT DEFAULT 0, "
                + "scope_type TINYINT DEFAULT 0, scope_product_ids VARCHAR(512), "
                // 与 sql/coupon-longterm-20261113.sql 迁移保持一致（内测 #007 发行/投放期）。
                + "grant_start_time TIMESTAMP, grant_end_time TIMESTAMP"
                + (mysql ? ") ENGINE=InnoDB" : ")"));
        jdbc.execute("CREATE TABLE yshop_coupon_user (id INT AUTO_INCREMENT PRIMARY KEY, shop_id VARCHAR(128), "
                + "shop_name VARCHAR(128), title VARCHAR(128), least DECIMAL(12,2), value DECIMAL(12,2), "
                + "start_time TIMESTAMP, end_time TIMESTAMP, type INT, score INT, instructions VARCHAR(255), "
                + "image VARCHAR(255), user_id INT, status INT, coupon_id INT, exchange_code VARCHAR(128), "
                + "create_time TIMESTAMP, update_time TIMESTAMP, creator VARCHAR(64), updater VARCHAR(64), "
                + "deleted TINYINT DEFAULT 0, "
                + "discount_type TINYINT, discount_percent INT, max_discount_fen INT, "
                + "scope_type TINYINT, scope_product_ids VARCHAR(512)"
                + (mysql ? ") ENGINE=InnoDB" : ")"));
    }

    private void insertCoupon(Long id, int receive) {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("INSERT INTO yshop_coupon (id,shop_id,shop_name,title,is_switch,least,value,start_time,end_time,"
                        + "type,receive,distribute,`limit`,deleted) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,0)",
                id, "0", "all", "Dinner offer", 1, new BigDecimal("20.00"), new BigDecimal("10.00"),
                Timestamp.valueOf(now.minusHours(1)), Timestamp.valueOf(now.plusHours(1)), 0, receive, 2, 0);
    }

    private static CouponUserIssueReqVO request(Long couponId) {
        var request = new CouponUserIssueReqVO(); request.setCouponId(couponId);
        request.setUserId(33L); request.setMallShopId(2L); return request;
    }

    private static LoginUser admin() {
        var user = new LoginUser(); user.setId(9L); user.setTenantId(7L); user.setUserType(2); return user;
    }
}
