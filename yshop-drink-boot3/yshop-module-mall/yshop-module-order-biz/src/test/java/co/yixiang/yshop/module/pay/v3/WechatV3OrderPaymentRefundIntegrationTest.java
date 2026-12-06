package co.yixiang.yshop.module.pay.v3;

import co.yixiang.yshop.framework.datasource.config.YshopDataSourceAutoConfiguration;
import co.yixiang.yshop.framework.mybatis.config.YshopMybatisAutoConfiguration;
import co.yixiang.yshop.framework.test.config.SqlInitializationTestConfiguration;
import co.yixiang.yshop.framework.common.constant.ShopConstants;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.bar.service.BarAssetService;
import co.yixiang.yshop.module.bar.service.BarOrderDrinkCardPayment;
import co.yixiang.yshop.module.bar.service.BarOrderGrantService;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.order.controller.app.order.param.AppPayParam;
import co.yixiang.yshop.module.order.api.OrderDrinkCardPaymentApi;
import co.yixiang.yshop.module.order.controller.app.order.vo.AppStoreOrderQueryVo;
import co.yixiang.yshop.module.order.controller.admin.storeorder.StoreOrderController;
import co.yixiang.yshop.module.order.controller.admin.storeorder.vo.StoreOrderRefundApplyVO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.WechatV3PaymentDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.WechatV3RefundDO;
import co.yixiang.yshop.module.order.dal.dataobject.storeordercartinfo.StoreOrderCartInfoDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderPaymentMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderRefundMapper;
import co.yixiang.yshop.module.order.service.storeorder.AppStoreOrderService;
import co.yixiang.yshop.module.order.service.storeorder.AppStoreOrderServiceImpl;
import co.yixiang.yshop.module.order.service.storeorder.StoreOrderService;
import co.yixiang.yshop.module.order.service.storeorder.StoreOrderServiceImpl;
import co.yixiang.yshop.module.order.service.storeordercartinfo.StoreOrderCartInfoService;
import co.yixiang.yshop.module.order.service.storeorderstatus.StoreOrderStatusService;
import co.yixiang.yshop.module.order.service.storeorder.WechatV3OrderPaymentService;
import co.yixiang.yshop.module.order.service.storeorder.WechatV3OrderRefundService;
import co.yixiang.yshop.module.order.enums.AdminShopScope;
import co.yixiang.yshop.module.coupon.dal.dataobject.couponuser.CouponUserDO;
import co.yixiang.yshop.module.coupon.service.couponuser.AppCouponUserService;
import co.yixiang.yshop.module.message.mq.producer.WeixinNoticeProducer;
import co.yixiang.yshop.module.product.dal.dataobject.storeproduct.StoreProductDO;
import co.yixiang.yshop.module.product.dal.dataobject.storeproductattrvalue.StoreProductAttrValueDO;
import co.yixiang.yshop.module.product.service.storeproduct.AppStoreProductService;
import co.yixiang.yshop.module.product.service.storeproductattrvalue.StoreProductAttrValueService;
import co.yixiang.yshop.module.pay.v3.api.*;
import com.wechat.pay.java.core.notification.NotificationConfig;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.core.notification.RSAPublicKeyNotificationConfig;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import org.apache.ibatis.session.SqlSessionFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceAutoConfigure;
import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.github.yulichang.autoconfigure.MybatisPlusJoinAutoConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.context.annotation.Import;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import javax.sql.DataSource;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.test.util.ReflectionTestUtils;
import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real V3 order/refund mappers against a fail-closed isolated datasource; facts come through the SDK parser. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        classes = WechatV3OrderPaymentRefundIntegrationTest.TestApplication.class)
@ActiveProfiles("unit-test")
@Import({WechatV3OrderPaymentService.class, WechatV3OrderRefundService.class,
        BarOrderGrantService.class, BarOrderDrinkCardPayment.class, BarAssetService.class,
        co.yixiang.yshop.module.bar.service.BarShopService.class,
        WechatV3OrderPaymentRefundIntegrationTest.MapperConfig.class,
        WechatV3OrderPaymentRefundIntegrationTest.AppOrderServiceConfig.class,
        WechatV3OrderPaymentRefundIntegrationTest.AdminOrderServiceConfig.class})
@TestPropertySource(properties = {
        "spring.datasource.url=${wechat.v3.audit.jdbc-url:jdbc:h2:mem:wechatv3;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=VALUE;DB_CLOSE_DELAY=-1;}",
        "spring.datasource.driver-class-name=${wechat.v3.audit.driver-class-name:org.h2.Driver}",
        "spring.datasource.username=${wechat.v3.audit.jdbc-user:sa}",
        "spring.datasource.password=${wechat.v3.audit.jdbc-password:}",
        "spring.sql.init.mode=never",
        "yshop.info.base-package=co.yixiang.yshop.module.order",
        "yshop.tenant.enable=false"
})
class WechatV3OrderPaymentRefundIntegrationTest {
    private static final String APP_ID = "wx834927bdc3a49fac";
    private static final String MCH_ID = "1900000001";
    private static final String KEY_ID = "PUB_KEY_ID_3000000001";
    private static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final String ORDER_ID = "river-v3-order-1";
    private static final String CARD_ORDER_ID = "1000001";
    private static final String TRANSACTION_ID = "420000000000000001";
    private static final String NOW = "2026-10-29T12:34:56+08:00";
    private static final String SUCCESS_UTC = "2026-10-29T04:34:56Z";
    private static final long USER_ID = 91L;
    private static final long PRODUCT_ID = 501L;
    private static final long MALL_SHOP_ID = 2L;
    private static final long BAR_SHOP_ID = 7001L;
    private static final int RECLAIM_GIFT_QTY = 3;
    private static final Pattern MYSQL_AUDIT_URL = Pattern.compile(
            "jdbc:mysql://127\\.0\\.0\\.1:(\\d{1,5})/wechat_v3_audit(?:\\?.*)?");
    private String testOutTradeNo;

    @SpringBootConfiguration
    @Import({YshopDataSourceAutoConfiguration.class, DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class, DruidDataSourceAutoConfigure.class,
            SqlInitializationTestConfiguration.class, YshopMybatisAutoConfiguration.class,
            MybatisPlusAutoConfiguration.class, MybatisPlusJoinAutoConfiguration.class})
    static class TestApplication { }

    @TestConfiguration(proxyBeanMethods = false)
    @MapperScan(basePackages = {"co.yixiang.yshop.module.order.dal.mysql.storeorder",
            "co.yixiang.yshop.module.bar.dal.mysql"})
    @EnableTransactionManagement
    static class MapperConfig {
        @Bean
        JdbcTemplate jdbcTemplate(DataSource source) { return new JdbcTemplate(source); }
    }

    static class AppOrderServiceTarget {
        AppStoreOrderServiceImpl spy;
    }

    static class AdminOrderServiceTarget {
        StoreOrderServiceImpl target;
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class AppOrderServiceConfig {
        @Bean AppOrderServiceTarget appOrderServiceTarget() { return new AppOrderServiceTarget(); }

        @Bean AppStoreOrderService appStoreOrderService(StoreOrderMapper orderMapper,
                WechatV3OrderPaymentMapper paymentMapper, WechatV3Gateway gateway,
                org.springframework.beans.factory.ObjectProvider<WechatV3OrderPaymentService> paymentServiceProvider,
                MemberUserService users, UserBillService bills, StoreOrderStatusService orderStatuses,
                StoreOrderCartInfoService cartInfos, AppCouponUserService coupons,
                AppStoreProductService products, StoreProductAttrValueService attrValues,
                WeixinNoticeProducer notices, ApplicationEventPublisher eventPublisher,
                PlatformTransactionManager transactionManager,
                AppOrderServiceTarget holder) {
            AppStoreOrderServiceImpl target = spy(new AppStoreOrderServiceImpl());
            holder.spy = target;
            org.springframework.test.util.ReflectionTestUtils.setField(target, "baseMapper", orderMapper);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "storeOrderMapper", orderMapper);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "wechatV3OrderPaymentMapper", paymentMapper);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "wechatV3Gateway", gateway);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "wechatV3PaymentServiceProvider", paymentServiceProvider);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "transactionManager", transactionManager);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "userService", users);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "billService", bills);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "storeOrderStatusService", orderStatuses);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "storeOrderCartInfoService", cartInfos);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "appCouponUserService", coupons);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "appStoreProductService", products);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "storeProductAttrValueService", attrValues);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "weixinNoticeProducer", notices);
            org.springframework.test.util.ReflectionTestUtils.setField(target, "paymentEvents", eventPublisher);

            ProxyFactory proxyFactory = new ProxyFactory(target);
            proxyFactory.setInterfaces(AppStoreOrderService.class);
            TransactionInterceptor transactionInterceptor = new TransactionInterceptor();
            transactionInterceptor.setTransactionManager(transactionManager);
            transactionInterceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
            proxyFactory.addAdvice(transactionInterceptor);
            return (AppStoreOrderService) proxyFactory.getProxy();
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class AdminOrderServiceConfig {
        @Bean AdminOrderServiceTarget adminOrderServiceTarget() { return new AdminOrderServiceTarget(); }

        @Bean StoreOrderService storeOrderService(StoreOrderMapper orderMapper,
                WechatV3OrderRefundService refunds, PlatformTransactionManager transactionManager,
                AdminOrderServiceTarget holder) {
            StoreOrderServiceImpl target = new StoreOrderServiceImpl();
            holder.target = target;
            ReflectionTestUtils.setField(target, "storeOrderMapper", orderMapper);
            ReflectionTestUtils.setField(target, "wechatV3OrderRefundService", refunds);
            ReflectionTestUtils.setField(target, "transactionManager", transactionManager);
            ProxyFactory proxyFactory = new ProxyFactory(target);
            proxyFactory.setInterfaces(StoreOrderService.class);
            TransactionInterceptor transactionInterceptor = new TransactionInterceptor();
            transactionInterceptor.setTransactionManager(transactionManager);
            transactionInterceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
            proxyFactory.addAdvice(transactionInterceptor);
            return (StoreOrderService) proxyFactory.getProxy();
        }
    }

    @Autowired private WechatV3OrderPaymentService paymentService;
    @Autowired private WechatV3OrderRefundService refundService;
    @Autowired private WechatV3OrderPaymentMapper paymentMapper;
    @Autowired private WechatV3OrderRefundMapper refundMapper;
    @Autowired private co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderRefundLogMapper refundLogMapper;
    @Autowired private co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderRefundMapper wechatV3RefundMapperForPreview;
    @Autowired private StoreOrderMapper orderMapper;
    @Autowired private AppStoreOrderService appStoreOrderService;
    @Autowired private BarOrderGrantService barGrants;
    @Autowired private OrderDrinkCardPaymentApi cardPayments;
    @Autowired private BarAssetService barAssets;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private AppOrderServiceTarget appOrderServiceTarget;
    @Autowired private StoreOrderService adminOrderService;
    @Autowired private AdminOrderServiceTarget adminOrderServiceTarget;
    @MockitoBean private WechatV3Gateway gateway;
    @MockitoBean private MemberUserService users;
    @MockitoBean private MemberUserApi barMembers;
    @MockitoBean private UserBillService bills;
    @MockitoBean private StoreOrderStatusService orderStatuses;
    @MockitoBean private StoreOrderCartInfoService cartInfos;
    @MockitoBean private AppCouponUserService coupons;
    @MockitoBean private AppStoreProductService products;
    @MockitoBean private StoreProductAttrValueService attrValues;
    @MockitoBean private WeixinNoticeProducer notices;

    @AfterEach
    void clearSecurityContext() {
        SecurityContextHolder.clearContext();
    }

    @BeforeEach
    void createOnlyDisposableTablesAndResetRows() {
        assertDisposableDatasource();
        testOutTradeNo = null;
        reset(appOrderServiceTarget.spy);
        com.baomidou.mybatisplus.core.metadata.TableInfoHelper.initTableInfo(
                new org.apache.ibatis.builder.MapperBuilderAssistant(
                        new com.baomidou.mybatisplus.core.MybatisConfiguration(), "wechat-v3-coupon-test"), CouponUserDO.class);
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_order_wechat_v3_payment (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                + "order_id VARCHAR(32) NOT NULL UNIQUE,out_trade_no VARCHAR(32) NOT NULL UNIQUE,app_id VARCHAR(64) NOT NULL,"
                + "mch_id VARCHAR(32) NOT NULL,payer_openid_hash CHAR(64) NULL,amount_fen BIGINT NOT NULL,currency VARCHAR(8) NOT NULL,status VARCHAR(32) NOT NULL,"
                + "expires_at DATETIME(3) NOT NULL,"
                + "transaction_id VARCHAR(64) NULL UNIQUE,jsapi_parameters TEXT NULL,success_time DATETIME(3) NULL,"
                + "next_query_at DATETIME(3) NULL,query_attempts INT NOT NULL DEFAULT 0,last_error_code VARCHAR(64) NULL,"
                + "create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_order_wechat_v3_refund (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                + "order_id VARCHAR(32) NOT NULL,out_refund_no VARCHAR(32) NOT NULL UNIQUE,app_id VARCHAR(64) NOT NULL,"
                + "mch_id VARCHAR(32) NOT NULL,transaction_id VARCHAR(64) NOT NULL,refund_amount_fen BIGINT NOT NULL,"
                + "amount_total_fen BIGINT NOT NULL,currency VARCHAR(8) NOT NULL,status VARCHAR(32) NOT NULL,refund_id VARCHAR(64) NULL UNIQUE,"
                + "success_time DATETIME(3) NULL,next_query_at DATETIME(3) NULL,query_attempts INT NOT NULL DEFAULT 0,last_error_code VARCHAR(64) NULL,"
                + "create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_store_order_refund_log (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                + "order_id VARCHAR(64) NOT NULL,order_pk BIGINT NULL,out_refund_no VARCHAR(64) NULL,channel VARCHAR(32) NOT NULL,"
                + "refund_amount_fen BIGINT NOT NULL,amount_total_fen BIGINT NULL,refund_reason VARCHAR(64) NOT NULL,"
                + "refund_reason_remark VARCHAR(255) NULL,operator_admin_id BIGINT NULL,operator_name VARCHAR(64) NULL,"
                + "status VARCHAR(32) NOT NULL,wechat_refund_id VARCHAR(64) NULL,result_msg VARCHAR(255) NULL,"
                + "tenant_id BIGINT NOT NULL DEFAULT 1,creator VARCHAR(64) NULL,create_time DATETIME(3) NULL,"
                + "updater VARCHAR(64) NULL,update_time DATETIME(3) NULL,deleted BIT NOT NULL DEFAULT 0) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS bar_order_refund_reservation (order_id VARCHAR(32) NOT NULL PRIMARY KEY,"
                + "out_refund_no VARCHAR(32) NOT NULL,status VARCHAR(32) NOT NULL,original_grant_status VARCHAR(32) NULL,"
                + "plan_json MEDIUMTEXT NULL,assets_reserved TINYINT(1) NOT NULL DEFAULT 0,last_error VARCHAR(255) NULL,"
                + "update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS bar_shop (id BIGINT NOT NULL PRIMARY KEY,name VARCHAR(64) NOT NULL,"
                + "status TINYINT NOT NULL DEFAULT 0,mall_shop_id BIGINT NULL) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS bar_member_asset (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                + "shop_id BIGINT NOT NULL,user_id BIGINT NOT NULL,asset_type VARCHAR(20) NOT NULL,item_id BIGINT NOT NULL DEFAULT 0,"
                + "qty BIGINT NOT NULL DEFAULT 0,creator VARCHAR(64) NULL DEFAULT '',create_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3),"
                + "updater VARCHAR(64) NULL DEFAULT '',update_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3),deleted BIT NOT NULL DEFAULT 0,"
                + "UNIQUE(shop_id,user_id,asset_type,item_id)) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS bar_asset_flow (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                + "shop_id BIGINT NOT NULL,user_id BIGINT NOT NULL,asset_type VARCHAR(20) NOT NULL,item_id BIGINT NOT NULL DEFAULT 0,"
                + "delta BIGINT NOT NULL,after_qty BIGINT NOT NULL,request_id VARCHAR(64) NULL,biz_type VARCHAR(20) NOT NULL,"
                + "biz_id BIGINT NULL,remark VARCHAR(200) NULL DEFAULT '',creator VARCHAR(64) NULL DEFAULT '',"
                + "create_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3),updater VARCHAR(64) NULL DEFAULT '',"
                + "update_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3),deleted BIT NOT NULL DEFAULT 0,"
                + "UNIQUE(shop_id,user_id,request_id)) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS bar_ticket_item (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                + "shop_id BIGINT NOT NULL,name VARCHAR(64) NOT NULL,denom_fen INT NOT NULL DEFAULT 0,status TINYINT NOT NULL DEFAULT 0,"
                + "creator VARCHAR(64) NULL DEFAULT '',create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),"
                + "updater VARCHAR(64) NULL DEFAULT '',update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),deleted BIT NOT NULL DEFAULT 0) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS bar_sku_grant (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                + "shop_id BIGINT NOT NULL,product_id BIGINT NOT NULL,asset_type VARCHAR(20) NOT NULL,item_id BIGINT NOT NULL DEFAULT 0,"
                + "qty BIGINT NOT NULL DEFAULT 0,creator VARCHAR(64) NULL DEFAULT '',create_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3),"
                + "updater VARCHAR(64) NULL DEFAULT '',update_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3),deleted BIT NOT NULL DEFAULT 0,"
                + "UNIQUE(shop_id,product_id,asset_type,item_id)) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS bar_order_grant (order_id VARCHAR(32) NOT NULL PRIMARY KEY,shop_id BIGINT NOT NULL,"
                + "user_id BIGINT NOT NULL,plan_json LONGTEXT NULL,auto_allowed BIT NOT NULL DEFAULT 1,status VARCHAR(20) NOT NULL,"
                + "last_error VARCHAR(200) NULL,create_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,"
                + "update_time DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS infra_config (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,category VARCHAR(64) NOT NULL,"
                + "type INT NOT NULL,name VARCHAR(128) NOT NULL,config_key VARCHAR(128) NOT NULL UNIQUE,value VARCHAR(255) NULL,"
                + "visible BIT NOT NULL DEFAULT 1,creator VARCHAR(64) NULL DEFAULT '',create_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3),"
                + "updater VARCHAR(64) NULL DEFAULT '',update_time DATETIME(3) NULL DEFAULT CURRENT_TIMESTAMP(3),deleted BIT NOT NULL DEFAULT 0) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_store_product (id BIGINT NOT NULL PRIMARY KEY,shop_id BIGINT NOT NULL,deleted BIT NOT NULL DEFAULT 0) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_store_order_cart_info (id BIGINT NOT NULL PRIMARY KEY,order_id VARCHAR(32) NOT NULL,"
                + "product_id BIGINT NOT NULL,number INT NOT NULL,spec VARCHAR(255) NULL) ENGINE=InnoDB");
        jdbc.execute("DROP TABLE IF EXISTS yshop_store_order");
        jdbc.execute("CREATE TABLE yshop_store_order (id BIGINT NOT NULL PRIMARY KEY,order_id VARCHAR(32) NOT NULL UNIQUE,"
                + "extend_order_id VARCHAR(32) NULL,uid BIGINT NULL,real_name VARCHAR(64) NULL,user_phone VARCHAR(32) NULL,"
                + "user_address VARCHAR(255) NULL,cart_id VARCHAR(255) NULL,freight_price DECIMAL(12,2) NULL,total_num INT NULL,"
                + "total_price DECIMAL(12,2) NULL,total_postage DECIMAL(12,2) NULL,pay_price DECIMAL(12,2) NULL,"
                + "pay_postage DECIMAL(12,2) NULL,deduction_price DECIMAL(12,2) NULL,coupon_id INT NULL,coupon_price DECIMAL(12,2) NULL,"
                + "discount_type TINYINT NULL,"
                + "paid INT NULL,pay_time DATETIME(3) NULL,pay_type VARCHAR(32) NULL,pay_asset VARCHAR(16) NULL,"
                + "drink_card_tenths_payable BIGINT NULL,drink_card_shop_id BIGINT NULL,order_type VARCHAR(32) NULL,status INT NULL,"
                + "refund_status INT NULL,refund_reason_wap_img VARCHAR(255) NULL,refund_reason_wap_explain VARCHAR(255) NULL,"
                + "refund_reason_time DATETIME(3) NULL,refund_reason_wap VARCHAR(255) NULL,refund_reason VARCHAR(255) NULL,"
                + "refund_price DECIMAL(12,2) NULL,refunded_fen BIGINT NOT NULL DEFAULT 0,delivery_sn VARCHAR(64) NULL,delivery_name VARCHAR(64) NULL,"
                + "delivery_type VARCHAR(32) NULL,delivery_id VARCHAR(64) NULL,delivery_time DATETIME(3) NULL,"
                + "gain_integral DECIMAL(12,2) NULL,use_integral DECIMAL(12,2) NULL,pay_integral DECIMAL(12,2) NULL,"
                + "back_integral DECIMAL(12,2) NULL,mark VARCHAR(255) NULL,`unique` VARCHAR(64) NULL,remark VARCHAR(255) NULL,"
                + "mer_id INT NULL,combination_id BIGINT NULL,pink_id BIGINT NULL,cost DECIMAL(12,2) NULL,seckill_id BIGINT NULL,"
                + "bargain_id INT NULL,verify_code VARCHAR(64) NULL,store_id INT NULL,shipping_type INT NULL,is_channel INT NULL,"
                + "is_system_del INT NULL,shop_id BIGINT NULL,shop_name VARCHAR(64) NULL,get_time DATETIME(3) NULL,number_id BIGINT NULL,"
                + "out_trade_no VARCHAR(100) NULL,cancel_status TINYINT NOT NULL DEFAULT 0,create_time DATETIME(3) NULL,update_time DATETIME(3) NULL,creator VARCHAR(64) NULL,"
                + "updater VARCHAR(64) NULL,deleted TINYINT NOT NULL DEFAULT 0) ENGINE=InnoDB");
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_order_create_request (id BIGINT PRIMARY KEY)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_order_number (id BIGINT PRIMARY KEY)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS order_create_test_stock (id BIGINT PRIMARY KEY)");
        jdbc.update("DELETE FROM yshop_order_wechat_v3_refund");
        jdbc.update("DELETE FROM yshop_order_wechat_v3_payment");
        jdbc.update("DELETE FROM bar_order_refund_reservation");
        jdbc.update("DELETE FROM bar_asset_flow");
        jdbc.update("DELETE FROM bar_member_asset");
        jdbc.update("DELETE FROM bar_order_grant");
        jdbc.update("DELETE FROM bar_sku_grant");
        jdbc.update("DELETE FROM yshop_store_order_cart_info");
        jdbc.update("DELETE FROM yshop_store_product");
        jdbc.update("DELETE FROM bar_shop");
        jdbc.update("DELETE FROM infra_config");
        jdbc.update("DELETE FROM yshop_store_order");
        jdbc.update("DELETE FROM yshop_order_create_request");
        jdbc.update("DELETE FROM yshop_order_number");
        jdbc.update("DELETE FROM order_create_test_stock");
        LocalDateTime orderCreatedAt = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).minusMinutes(5);
        jdbc.update("INSERT INTO yshop_store_order(id,order_id,uid,paid,status,refund_status,is_system_del,pay_price,pay_type,pay_asset,"
                + "coupon_id,shop_id,create_time,deleted) VALUES(1,?,?,0,0,0,0,10.00,'','CASH',1,?,?,0)",
                ORDER_ID, USER_ID, MALL_SHOP_ID, java.sql.Timestamp.valueOf(orderCreatedAt));
        jdbc.update("INSERT INTO yshop_store_order(id,order_id,uid,paid,status,refund_status,is_system_del,pay_price,pay_type,pay_asset,"
                + "shop_id,drink_card_tenths_payable,drink_card_shop_id,deleted) VALUES(2,?,?,1,0,0,0,0.00,'drink_card','DRINK_CARD',?,?,?,0)",
                CARD_ORDER_ID, USER_ID, MALL_SHOP_ID, 11L, BAR_SHOP_ID);
        jdbc.update("INSERT INTO bar_shop(id,name,status,mall_shop_id) VALUES(?,?,0,?)", BAR_SHOP_ID, "isolated-test", MALL_SHOP_ID);
        jdbc.update("INSERT INTO yshop_store_product(id,shop_id,deleted) VALUES(?,?,0)", PRODUCT_ID, MALL_SHOP_ID);
        jdbc.update("INSERT INTO yshop_store_order_cart_info(id,order_id,product_id,number,spec) VALUES(1,?,?,1,'large|oat|light-ice')",
                ORDER_ID, PRODUCT_ID);
        jdbc.update("INSERT INTO bar_sku_grant(shop_id,product_id,asset_type,item_id,qty,deleted) VALUES(?,?,?,0,?,0)",
                BAR_SHOP_ID, PRODUCT_ID, "CHIP", RECLAIM_GIFT_QTY);

        MemberUserDO user = new MemberUserDO();
        user.setId(USER_ID); user.setRoutineOpenid("synthetic-openid"); user.setNowMoney(java.math.BigDecimal.ZERO);
        when(users.getUser(USER_ID)).thenReturn(user);
        MemberUserRespDTO barUser = new MemberUserRespDTO();
        barUser.setId(USER_ID); barUser.setStatus(0);
        when(barMembers.getUser(USER_ID)).thenReturn(barUser);
        when(barMembers.getVerifiedRoutineOpenId(USER_ID)).thenReturn("synthetic-openid");
        when(gateway.isEnabled()).thenReturn(true);
        when(gateway.merchantIdentity()).thenReturn(new WechatMerchantIdentity(APP_ID, MCH_ID));

        CouponUserDO coupon = new CouponUserDO();
        coupon.setId(1); coupon.setUserId(Math.toIntExact(USER_ID)); coupon.setStatus(1);
        when(coupons.getOne(any(Wrapper.class))).thenReturn(coupon);
        when(coupons.updateById(any(CouponUserDO.class))).thenReturn(true);
        StoreProductDO product = new StoreProductDO(); product.setId(PRODUCT_ID);
        when(products.getById(PRODUCT_ID)).thenReturn(product);
        StoreProductAttrValueDO attr = new StoreProductAttrValueDO(); attr.setProductId(PRODUCT_ID);
        when(attrValues.getOne(any(Wrapper.class))).thenReturn(attr);
        when(cartInfos.list(any(Wrapper.class))).thenReturn(List.of(
                stockLine(2, PRODUCT_ID, "large|oat|light-ice"),
                stockLine(1, PRODUCT_ID, "small|dairy|no-ice")));
        when(bills.getOne(any(Wrapper.class))).thenReturn(null);

    }

    @Test
    void prepayCommitsFrozenExactAmountBeforeGatewayAndSignedPaymentRefundFactsConvergeOnce() throws Exception {
        AtomicBoolean gatewayOutsideTransaction = new AtomicBoolean();
        java.util.concurrent.atomic.AtomicReference<WechatJsapiPayRequest> frozenPrepayRequest =
                new java.util.concurrent.atomic.AtomicReference<>();
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenAnswer(invocation -> {
            gatewayOutsideTransaction.set(!TransactionSynchronizationManager.isActualTransactionActive());
            frozenPrepayRequest.set(invocation.getArgument(0, WechatJsapiPayRequest.class));
            assertEquals(0, jdbc.queryForObject("SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
            assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_order_wechat_v3_payment WHERE order_id=? AND amount_fen=1000 AND app_id=? AND mch_id=?",
                    Integer.class, ORDER_ID, APP_ID, MCH_ID));
        assertEquals(sha256Hex("synthetic-openid"), jdbc.queryForObject(
                "SELECT payer_openid_hash FROM yshop_order_wechat_v3_payment WHERE order_id=?", String.class, ORDER_ID));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_order_wechat_v3_payment WHERE order_id=? AND payer_openid_hash=?",
                Integer.class, ORDER_ID, "synthetic-openid"));
            return new WechatJsapiPayParameters(APP_ID, "1761712496", "sdk-nonce", "prepay_id=opaque", "RSA", "sdk-signature");
        });
        Map<String,Object> response = paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        assertEquals(3, response.get("payment_version"));
        assertEquals("JSAPI", response.get("trade_type"));
        assertTrue(gatewayOutsideTransaction.get());
        LocalDateTime createTime = jdbc.queryForObject("SELECT create_time FROM yshop_store_order WHERE order_id=?",
                java.sql.Timestamp.class, ORDER_ID).toLocalDateTime();
        LocalDateTime expectedExpiry = createTime.plusMinutes(ShopConstants.ORDER_OUTTIME_UNPAY);
        assertEquals(expectedExpiry, paymentMapper.getByOrder(ORDER_ID).getExpiresAt());
        assertEquals(expectedExpiry, frozenPrepayRequest.get().expiresAt()
                .atZoneSameInstant(ZoneId.of("Asia/Shanghai")).toLocalDateTime());
        assertEquals("WV3:" + testOutTradeNo, jdbc.queryForObject(
                "SELECT out_trade_no FROM yshop_store_order WHERE order_id=?", String.class, ORDER_ID));

        SignedCallbackGateway parser = signedCallbackGateway();
        WechatPaymentFact paymentFact = parser.gateway.parsePaymentNotification(
                parser.notice(paymentResource("SUCCESS", 1000), "payment"));
        jdbc.update("UPDATE yshop_order_wechat_v3_payment SET next_query_at='2026-10-29 00:00:00' WHERE order_id=?", ORDER_ID);
        when(gateway.query(any(WechatPaymentQuery.class))).thenReturn(paymentFact);
        ExecutorService paymentWorkers = Executors.newFixedThreadPool(2);
        CountDownLatch paymentStart = new CountDownLatch(1);
        try {
            Future<?> callback = paymentWorkers.submit(() -> { await(paymentStart); paymentService.applyPaymentFact(paymentFact); });
            Future<?> query = paymentWorkers.submit(() -> { await(paymentStart); paymentService.queryDuePayments(); });
            paymentStart.countDown();
            callback.get(20, TimeUnit.SECONDS);
            query.get(20, TimeUnit.SECONDS);
        } finally {
            paymentWorkers.shutdownNow();
            assertTrue(paymentWorkers.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertEquals("PAID", paymentMapper.getByOrder(ORDER_ID).getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals(1, org.mockito.Mockito.mockingDetails(appOrderServiceTarget.spy).getInvocations().stream()
                .filter(i -> i.getMethod().getName().equals("paySuccessNoticeV3")).count());
        assertEquals(0, barGrants.onOrderPaid(ORDER_ID));
        assertEquals(3L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND item_id=0",
                Long.class, BAR_SHOP_ID, USER_ID));
        assertEquals(java.time.LocalDateTime.of(2026, 10, 29, 12, 34, 56), jdbc.queryForObject(
                "SELECT success_time FROM yshop_order_wechat_v3_payment WHERE order_id=?", java.sql.Timestamp.class, ORDER_ID)
                .toLocalDateTime());
        assertEquals("PAID", paymentService.paymentStatus(ORDER_ID, USER_ID).get("state"));

        AtomicBoolean refundGatewayOutsideTransaction = new AtomicBoolean();
        when(gateway.refund(any(WechatRefundRequest.class))).thenAnswer(invocation -> {
            refundGatewayOutsideTransaction.set(!TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals(1, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
            assertEquals(0L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND item_id=0",
                    Long.class, BAR_SHOP_ID, USER_ID));
            WechatRefundRequest request = invocation.getArgument(0, WechatRefundRequest.class);
            return refundFact("PROCESSING", "wx-refund-1", TRANSACTION_ID, request.outTradeNo(), request.outRefundNo());
        });
        refundService.requestFullRefund(ORDER_ID, new java.math.BigDecimal("10.00"));
        assertTrue(refundGatewayOutsideTransaction.get());
        WechatV3RefundDO pending = refundMapper.lockLatestByOrder(ORDER_ID);
        assertEquals("PROCESSING", pending.getStatus());

        SignedCallbackGateway callbackParser = signedCallbackGateway();
        String badTxResource = refundResource(pending.getOutRefundNo(), "WRONG-TRANSACTION");
        WechatRefundFact wrongTx = callbackParser.gateway.parseRefundNotification(callbackParser.notice(badTxResource, "refund"));
        assertThrows(RuntimeException.class, () -> refundService.applyRefundFact(wrongTx));
        assertThrows(RuntimeException.class, () -> refundService.applyRefundFact(new WechatRefundFact(
                testOutTradeNo, pending.getOutRefundNo(), "wx-refund-1", TRANSACTION_ID,
                APP_ID, "wrong-mch", 1000L, 1000L, "CNY", "PROCESSING", null)));
        assertThrows(RuntimeException.class, () -> refundService.applyRefundFact(new WechatRefundFact(
                testOutTradeNo, pending.getOutRefundNo(), "wx-refund-1", TRANSACTION_ID,
                "wx-other", MCH_ID, 1000L, 1000L, "CNY", "PROCESSING", null)));
        assertThrows(RuntimeException.class, () -> refundService.applyRefundFact(new WechatRefundFact(
                testOutTradeNo, pending.getOutRefundNo(), "wx-refund-1", TRANSACTION_ID,
                APP_ID, MCH_ID, 999L, 1000L, "CNY", "PROCESSING", null)));
        assertThrows(RuntimeException.class, () -> refundService.applyRefundFact(new WechatRefundFact(
                testOutTradeNo, pending.getOutRefundNo(), "wx-refund-1", TRANSACTION_ID,
                APP_ID, MCH_ID, 1000L, 1000L, "USD", "PROCESSING", null)));
        assertThrows(RuntimeException.class, () -> refundService.applyRefundFact(new WechatRefundFact(
                testOutTradeNo, pending.getOutRefundNo(), "different-refund-id", TRANSACTION_ID,
                APP_ID, MCH_ID, 1000L, 1000L, "CNY", "PROCESSING", null)));
        assertEquals("PROCESSING", refundMapper.lockLatestByOrder(ORDER_ID).getStatus());
        assertEquals("wx-refund-1", refundMapper.lockLatestByOrder(ORDER_ID).getRefundId());

        WechatRefundFact signedSuccess = callbackParser.gateway.parseRefundNotification(
                callbackParser.notice(refundResource(pending.getOutRefundNo(), TRANSACTION_ID), "refund"));
        jdbc.update("UPDATE yshop_order_wechat_v3_refund SET next_query_at='2026-10-29 00:00:00' WHERE out_refund_no=?",
                pending.getOutRefundNo());
        when(gateway.queryRefund(any(WechatRefundQuery.class))).thenReturn(signedSuccess);

        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<?> callback = workers.submit(() -> { await(start); refundService.applyRefundFact(signedSuccess); });
            Future<?> query = workers.submit(() -> { await(start); refundService.queryDueRefunds(); });
            start.countDown();
            callback.get(20, TimeUnit.SECONDS);
            query.get(20, TimeUnit.SECONDS);
        } finally {
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }

        assertEquals("SUCCEEDED", refundMapper.lockLatestByOrder(ORDER_ID).getStatus());
        refundService.applyRefundFact(signedSuccess); // A repeated success callback must not reclaim twice.
        assertEquals(2, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals(10.00, jdbc.queryForObject("SELECT refund_price FROM yshop_store_order WHERE order_id=?", Double.class, ORDER_ID));
        verify(coupons, times(1)).updateById(any(CouponUserDO.class));
        verify(products, times(1)).incProductStock(2, PRODUCT_ID, "large,oat,light-ice", 0L, null);
        verify(products, times(1)).incProductStock(1, PRODUCT_ID, "small,dairy,no-ice", 0L, null);
        assertEquals(0L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND item_id=0",
                Long.class, BAR_SHOP_ID, USER_ID));
        assertEquals("REFUNDED", jdbc.queryForObject("SELECT status FROM bar_order_refund_reservation WHERE order_id=?", String.class, ORDER_ID));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND delta<0",
                Integer.class, BAR_SHOP_ID, USER_ID));
        verify(appOrderServiceTarget.spy, times(1)).completeRefundOrder(ORDER_ID, 1000L, true);
    }

    @Test
    void cachedOrUnknownIntentCannotBeReusedByAnotherVerifiedOpenId() {
        when(barMembers.getVerifiedRoutineOpenId(USER_ID))
                .thenReturn("synthetic-openid", "other-verified-openid", "other-verified-openid");
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));

        paymentService.prepare(USER_ID, payParam("10.00"));
        WechatV3PaymentDO original = paymentMapper.getByOrder(ORDER_ID);
        assertEquals(sha256Hex("synthetic-openid"), original.getPayerOpenidHash());

        for (String status : List.of("WAITING_PAYMENT", "PREPAY_UNKNOWN")) {
            jdbc.update("UPDATE yshop_order_wechat_v3_payment SET status=? WHERE order_id=?", status, ORDER_ID);
            ServiceException error = assertThrows(ServiceException.class,
                    () -> paymentService.prepare(USER_ID, payParam("10.00")));
            assertEquals(1008007028, error.getCode());
            WechatV3PaymentDO retained = paymentMapper.getByOrder(ORDER_ID);
            assertEquals(original.getOutTradeNo(), retained.getOutTradeNo());
            assertEquals(original.getPayerOpenidHash(), retained.getPayerOpenidHash());
            assertEquals(status, retained.getStatus());
        }
        verify(gateway, times(1)).prepay(any(WechatJsapiPayRequest.class));
    }

    @Test
    void legacyIntentWithoutPayerHashIsPreservedButCannotBePrepaidAgain() {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        WechatV3PaymentDO original = paymentMapper.getByOrder(ORDER_ID);
        jdbc.update("UPDATE yshop_order_wechat_v3_payment SET payer_openid_hash=NULL WHERE order_id=?", ORDER_ID);

        ServiceException error = assertThrows(ServiceException.class,
                () -> paymentService.prepare(USER_ID, payParam("10.00")));

        assertEquals(1008007028, error.getCode());
        WechatV3PaymentDO retained = paymentMapper.getByOrder(ORDER_ID);
        assertEquals(original.getOutTradeNo(), retained.getOutTradeNo());
        assertNull(retained.getPayerOpenidHash());
        assertEquals("WAITING_PAYMENT", retained.getStatus());
        verify(gateway, times(1)).prepay(any(WechatJsapiPayRequest.class));
    }

    @Test
    void prepayCannotUseLegacyRoutineOpenIdWithoutFormalLoginProof() {
        when(barMembers.getVerifiedRoutineOpenId(USER_ID)).thenReturn(null);

        ServiceException error = assertThrows(ServiceException.class,
                () -> paymentService.prepare(USER_ID, payParam("10.00")));

        assertEquals(co.yixiang.yshop.module.order.enums.ErrorCodeConstants.WECHAT_MINI_LOGIN_REQUIRED.getCode(),
                error.getCode());
        assertNull(paymentMapper.getByOrder(ORDER_ID));
        verify(gateway, never()).prepay(any(WechatJsapiPayRequest.class));
    }

    @Test
    void exactAmountAndMerchantFactMismatchAreRejectedWithoutMutatingPayment() throws Exception {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        assertThrows(RuntimeException.class, () -> paymentService.prepare(USER_ID, payParam("9.99")));
        verify(gateway, never()).prepay(any(WechatJsapiPayRequest.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_order_wechat_v3_payment", Integer.class));

        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        WechatPaymentFact badAmount = new WechatPaymentFact(testOutTradeNo, TRANSACTION_ID, APP_ID, MCH_ID,
                999L, "CNY", "SUCCESS", OffsetDateTime.parse(NOW));
        assertThrows(RuntimeException.class, () -> paymentService.applyPaymentFact(badAmount));
        WechatPaymentFact wrongMerchant = new WechatPaymentFact(testOutTradeNo, TRANSACTION_ID, APP_ID, "wrong-mch",
                1000L, "CNY", "SUCCESS", OffsetDateTime.parse(NOW));
        assertThrows(RuntimeException.class, () -> paymentService.applyPaymentFact(wrongMerchant));
        WechatPaymentFact wrongApp = new WechatPaymentFact(testOutTradeNo, TRANSACTION_ID, "wx-other", MCH_ID,
                1000L, "CNY", "SUCCESS", OffsetDateTime.parse(NOW));
        assertThrows(RuntimeException.class, () -> paymentService.applyPaymentFact(wrongApp));
        assertEquals(0, jdbc.queryForObject("SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals("WAITING_PAYMENT", paymentMapper.getByOrder(ORDER_ID).getStatus());
    }

    @Test
    void paymentCallbackBusinessFailureRollsBackThePaidFactAndAllowsQueryRetry() throws Exception {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        SignedCallbackGateway parser = signedCallbackGateway();
        WechatPaymentFact signedFact = parser.gateway.parsePaymentNotification(
                parser.notice(paymentResource("SUCCESS", 1000), "payment"));
        doThrow(new IllegalStateException("synthetic member-side payment hook failure"))
                .when(users).incPayCount(USER_ID);

        assertThrows(RuntimeException.class, () -> paymentService.applyPaymentFact(signedFact));
        assertEquals("WAITING_PAYMENT", paymentMapper.getByOrder(ORDER_ID).getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
    }

    @Test
    void partialRefundBooksFractionNeverReclaimsBenefitsAndFinalSliceReclaimsEverything() throws Exception {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        SignedCallbackGateway parser = signedCallbackGateway();
        paymentService.applyPaymentFact(parser.gateway.parsePaymentNotification(
                parser.notice(paymentResource("SUCCESS", 1000), "payment")));
        assertEquals(0, barGrants.onOrderPaid(ORDER_ID));
        AtomicInteger refundAttempts = new AtomicInteger();
        when(gateway.refund(any(WechatRefundRequest.class))).thenAnswer(invocation -> {
            WechatRefundRequest request = invocation.getArgument(0, WechatRefundRequest.class);
            long slice = request.refundAmountFen();
            return refundFact("PROCESSING", "wx-refund-p" + refundAttempts.incrementAndGet(),
                    TRANSACTION_ID, request.outTradeNo(), request.outRefundNo(), slice, 1000L);
        });

        // 部分退款（9.99 元）：被接受；不预占 bar 权益、不回收赠品、只记账。
        refundService.requestRefund(ORDER_ID, 999L, "顾客协商退款", "少上一份小食", 8L, "管理员#8", MALL_SHOP_ID);
        WechatV3RefundDO first = refundMapper.lockLatestByOrder(ORDER_ID);
        assertEquals(999L, first.getRefundAmountFen());
        assertEquals(1000L, first.getAmountTotalFen());
        assertEquals("PROCESSING", first.getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_order_refund_reservation", Integer.class));
        assertEquals(3L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND item_id=0",
                Long.class, BAR_SHOP_ID, USER_ID));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_store_order_refund_log WHERE out_refund_no=? AND status='SUBMITTED'", Integer.class, first.getOutRefundNo()));

        // 部分退款成功回调：订单转「部分退款(3)」，累计已退 9.99；赠品不动。
        SignedCallbackGateway refundParser = signedCallbackGateway();
        WechatV3RefundDO firstDuring = refundMapper.getByOutRefundNo(first.getOutRefundNo());
        refundService.applyRefundFact(refundParser.gateway.parseRefundNotification(refundParser.notice(
                refundResource(first.getOutRefundNo(), TRANSACTION_ID, "SUCCESS", firstDuring.getRefundId(), 999L), "refund")));
        WechatV3RefundDO firstAfter = refundMapper.getByOutRefundNo(first.getOutRefundNo());
        assertEquals("SUCCEEDED", firstAfter.getStatus());
        assertEquals(3, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals(999L, jdbc.queryForObject("SELECT refunded_fen FROM yshop_store_order WHERE order_id=?", Long.class, ORDER_ID));
        assertEquals(3L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND item_id=0",
                Long.class, BAR_SHOP_ID, USER_ID));

        // 超额拦截：可退余额只剩 1 分。
        assertThrows(RuntimeException.class, () -> refundService.requestRefund(ORDER_ID, 2L, "超额", null, 8L, "管理员#8", MALL_SHOP_ID));
        verify(gateway, times(1)).refund(any(WechatRefundRequest.class));

        // 退最后一分：final 分支回收权益，订单转「已退款(2)」。
        refundService.requestRefund(ORDER_ID, 1L, "退尾款", null, 8L, "管理员#8", MALL_SHOP_ID);
        WechatV3RefundDO last = refundMapper.lockLatestByOrder(ORDER_ID);
        assertNotEquals(first.getOutRefundNo(), last.getOutRefundNo());
        WechatV3RefundDO lastDuring = refundMapper.getByOutRefundNo(last.getOutRefundNo());
        refundService.applyRefundFact(refundParser.gateway.parseRefundNotification(refundParser.notice(
                refundResource(last.getOutRefundNo(), TRANSACTION_ID, "SUCCESS", lastDuring.getRefundId(), 1L), "refund")));
        assertEquals(2, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals(1000L, jdbc.queryForObject("SELECT refunded_fen FROM yshop_store_order WHERE order_id=?", Long.class, ORDER_ID));
        assertEquals(0L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND item_id=0",
                Long.class, BAR_SHOP_ID, USER_ID));
        // 审计：三笔记录（SUBMITTED×2 + MANUAL×0），终态 SUCCEEDED×2。
        assertEquals("SUCCEEDED", jdbc.queryForObject("SELECT status FROM yshop_store_order_refund_log WHERE out_refund_no=?", String.class, first.getOutRefundNo()));
        assertEquals("SUCCEEDED", jdbc.queryForObject("SELECT status FROM yshop_store_order_refund_log WHERE out_refund_no=?", String.class, last.getOutRefundNo()));
        assertEquals(lastDuring.getRefundId(), jdbc.queryForObject("SELECT wechat_refund_id FROM yshop_store_order_refund_log WHERE out_refund_no=?", String.class, last.getOutRefundNo()));
        verify(gateway, times(2)).refund(any(WechatRefundRequest.class));
    }

    @Test
    void insufficientRightsCreatesManualReviewAndNeverCallsWechatRefund() throws Exception {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        SignedCallbackGateway parser = signedCallbackGateway();
        paymentService.applyPaymentFact(parser.gateway.parsePaymentNotification(
                parser.notice(paymentResource("SUCCESS", 1000), "payment")));
        assertEquals(0, barGrants.onOrderPaid(ORDER_ID));
        barAssets.change(BAR_SHOP_ID, USER_ID, BarAssetType.CHIP, 0L, -RECLAIM_GIFT_QTY,
                "CONSUME", null, "isolate insufficient-rights regression");
        assertThrows(RuntimeException.class, () -> refundService.requestFullRefund(ORDER_ID, new java.math.BigDecimal("10.00")));
        assertEquals("MANUAL_REVIEW_REQUIRED", refundMapper.lockLatestByOrder(ORDER_ID).getStatus());
        assertEquals(0L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND item_id=0",
                Long.class, BAR_SHOP_ID, USER_ID));
        assertEquals(1, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        verify(gateway, never()).refund(any(WechatRefundRequest.class));
    }

    @Test
    void closedRefundReleasesReservedGiftsAndLaterAdminRetryUsesANewRefundNumber() throws Exception {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        SignedCallbackGateway paymentParser = signedCallbackGateway();
        paymentService.applyPaymentFact(paymentParser.gateway.parsePaymentNotification(
                paymentParser.notice(paymentResource("SUCCESS", 1000), "payment")));
        assertEquals(0, barGrants.onOrderPaid(ORDER_ID));
        AtomicInteger remoteRefundAttempts = new AtomicInteger();
        when(gateway.refund(any(WechatRefundRequest.class))).thenAnswer(invocation -> {
            WechatRefundRequest request = invocation.getArgument(0, WechatRefundRequest.class);
            return refundFact("PROCESSING", "wx-refund-" + remoteRefundAttempts.incrementAndGet(),
                    TRANSACTION_ID, request.outTradeNo(), request.outRefundNo());
        });
        refundService.requestFullRefund(ORDER_ID, new java.math.BigDecimal("10.00"));
        WechatV3RefundDO first = refundMapper.lockLatestByOrder(ORDER_ID);
        assertEquals(0L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND item_id=0",
                Long.class, BAR_SHOP_ID, USER_ID));

        SignedCallbackGateway refundParser = signedCallbackGateway();
        WechatRefundFact closed = refundParser.gateway.parseRefundNotification(refundParser.notice(
                refundResource(first.getOutRefundNo(), TRANSACTION_ID, "CLOSED"), "refund"));
        refundService.applyRefundFact(closed);
        assertEquals("FAILED", refundMapper.lockLatestByOrder(ORDER_ID).getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertNull(jdbc.queryForObject("SELECT refund_price FROM yshop_store_order WHERE order_id=?", java.math.BigDecimal.class, ORDER_ID));
        assertEquals(3L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND item_id=0",
                Long.class, BAR_SHOP_ID, USER_ID));
        assertEquals("RELEASED", jdbc.queryForObject("SELECT status FROM bar_order_refund_reservation WHERE order_id=?", String.class, ORDER_ID));

        refundService.requestFullRefund(ORDER_ID, new java.math.BigDecimal("10.00"));
        WechatV3RefundDO retry = refundMapper.lockLatestByOrder(ORDER_ID);
        assertNotEquals(first.getOutRefundNo(), retry.getOutRefundNo());
        assertEquals("PROCESSING", retry.getStatus());
        assertEquals(0L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? AND asset_type='CHIP' AND item_id=0",
                Long.class, BAR_SHOP_ID, USER_ID));
        verify(gateway, times(2)).refund(any(WechatRefundRequest.class));
    }

    @Test
    void closedRefundBeforeGrantRestoresOrderAndAllowsOneDelayedGrant() throws Exception {
        barGrants.setAutoEnabled(BAR_SHOP_ID, false);
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        SignedCallbackGateway paymentParser = signedCallbackGateway();
        paymentService.applyPaymentFact(paymentParser.gateway.parsePaymentNotification(
                paymentParser.notice(paymentResource("SUCCESS", 1000), "payment")));
        assertEquals("DISABLED", barGrants.status(ORDER_ID).getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_member_asset WHERE shop_id=? AND user_id=? "
                + "AND asset_type='CHIP' AND item_id=0", Integer.class, BAR_SHOP_ID, USER_ID));

        when(gateway.refund(any(WechatRefundRequest.class))).thenAnswer(invocation -> {
            WechatRefundRequest request = invocation.getArgument(0, WechatRefundRequest.class);
            return refundFact("PROCESSING", "wx-refund-1", TRANSACTION_ID, request.outTradeNo(), request.outRefundNo());
        });
        refundService.requestFullRefund(ORDER_ID, new java.math.BigDecimal("10.00"));
        WechatV3RefundDO attempt = refundMapper.lockLatestByOrder(ORDER_ID);
        assertEquals(0L, jdbc.queryForObject("SELECT COALESCE((SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? "
                + "AND asset_type='CHIP' AND item_id=0),0)", Long.class, BAR_SHOP_ID, USER_ID));

        SignedCallbackGateway refundParser = signedCallbackGateway();
        WechatRefundFact closed = refundParser.gateway.parseRefundNotification(refundParser.notice(
                refundResource(attempt.getOutRefundNo(), TRANSACTION_ID, "CLOSED"), "refund"));
        refundService.applyRefundFact(closed);
        refundService.applyRefundFact(closed);
        assertEquals("FAILED", refundMapper.lockLatestByOrder(ORDER_ID).getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertNull(jdbc.queryForObject("SELECT refund_price FROM yshop_store_order WHERE order_id=?", java.math.BigDecimal.class, ORDER_ID));

        assertEquals(1, barGrants.onOrderPaid(ORDER_ID));
        assertEquals(0, barGrants.onOrderPaid(ORDER_ID));
        assertEquals(3L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? "
                + "AND asset_type='CHIP' AND item_id=0", Long.class, BAR_SHOP_ID, USER_ID));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE shop_id=? AND user_id=? "
                + "AND asset_type='CHIP' AND delta>0", Integer.class, BAR_SHOP_ID, USER_ID));
    }

    @Test
    void couponOwnerOrUsedStatusChangeAfterPreflightRollsBackTheRefundReverse() throws Exception {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        SignedCallbackGateway paymentParser = signedCallbackGateway();
        paymentService.applyPaymentFact(paymentParser.gateway.parsePaymentNotification(
                paymentParser.notice(paymentResource("SUCCESS", 1000), "payment")));
        assertEquals(0, barGrants.onOrderPaid(ORDER_ID));

        when(gateway.refund(any(WechatRefundRequest.class))).thenAnswer(invocation -> {
            WechatRefundRequest request = invocation.getArgument(0, WechatRefundRequest.class);
            return refundFact("PROCESSING", "wx-refund-1", TRANSACTION_ID, request.outTradeNo(), request.outRefundNo());
        });
        refundService.requestFullRefund(ORDER_ID, new java.math.BigDecimal("10.00"));
        WechatV3RefundDO pending = refundMapper.lockLatestByOrder(ORDER_ID);
        assertEquals("PROCESSING", pending.getStatus());
        assertEquals(0L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? "
                + "AND asset_type='CHIP' AND item_id=0", Long.class, BAR_SHOP_ID, USER_ID));

        CouponUserDO formerlyOwnedAndUsable = new CouponUserDO();
        formerlyOwnedAndUsable.setId(1); formerlyOwnedAndUsable.setUserId(Math.toIntExact(USER_ID));
        formerlyOwnedAndUsable.setStatus(1);
        when(coupons.getOne(any(Wrapper.class))).thenReturn(formerlyOwnedAndUsable, null);
        SignedCallbackGateway refundParser = signedCallbackGateway();
        WechatRefundFact success = refundParser.gateway.parseRefundNotification(refundParser.notice(
                refundResource(pending.getOutRefundNo(), TRANSACTION_ID), "refund"));

        assertThrows(RuntimeException.class, () -> refundService.applyRefundFact(success));
        assertEquals("PROCESSING", refundMapper.lockLatestByOrder(ORDER_ID).getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals(new java.math.BigDecimal("10.00"), jdbc.queryForObject(
                "SELECT refund_price FROM yshop_store_order WHERE order_id=?", java.math.BigDecimal.class, ORDER_ID));
        assertEquals("PREPARED", jdbc.queryForObject("SELECT status FROM bar_order_refund_reservation WHERE order_id=?",
                String.class, ORDER_ID));
        assertEquals(0L, jdbc.queryForObject("SELECT qty FROM bar_member_asset WHERE shop_id=? AND user_id=? "
                + "AND asset_type='CHIP' AND item_id=0", Long.class, BAR_SHOP_ID, USER_ID));
        verify(coupons, never()).updateById(any(CouponUserDO.class));
        verify(products, never()).incProductStock(anyInt(), anyLong(), anyString(), anyLong(), any());
        org.mockito.ArgumentCaptor<Wrapper<CouponUserDO>> couponQueries = org.mockito.ArgumentCaptor.forClass(Wrapper.class);
        verify(coupons, atLeast(2)).getOne(couponQueries.capture());
        for (Wrapper<CouponUserDO> query : couponQueries.getAllValues()) {
            String sql = query.getSqlSegment().toLowerCase();
            assertTrue(sql.contains("user_id"));
            assertTrue(sql.contains("status"));
        }
    }

    @Test
    void adminControllerServiceCoordinatorReleasesOuterTransactionAndOrderLockBeforeRemoteRefund() throws Exception {
        payOrderWithV3Success();
        AtomicBoolean gatewayOutsideTransaction = new AtomicBoolean();
        AtomicBoolean secondConnectionAcquiredOrderLock = new AtomicBoolean();
        when(gateway.refund(any(WechatRefundRequest.class))).thenAnswer(invocation -> {
            gatewayOutsideTransaction.set(!TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals(1, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?",
                    Integer.class, ORDER_ID));
            assertEquals("PREPARED", jdbc.queryForObject("SELECT status FROM yshop_order_wechat_v3_refund WHERE order_id=?",
                    String.class, ORDER_ID));
            try (java.sql.Connection connection = dataSource.getConnection()) {
                connection.setAutoCommit(false);
                try (java.sql.PreparedStatement statement = connection.prepareStatement(
                        "SELECT id FROM yshop_store_order WHERE order_id=? FOR UPDATE")) {
                    statement.setQueryTimeout(3);
                    statement.setString(1, ORDER_ID);
                    try (java.sql.ResultSet result = statement.executeQuery()) {
                        assertTrue(result.next());
                    }
                }
                connection.rollback();
                secondConnectionAcquiredOrderLock.set(true);
            } catch (Exception failure) {
                throw new AssertionError("A second connection could not lock the order while gateway call was active", failure);
            }
            WechatRefundRequest request = invocation.getArgument(0, WechatRefundRequest.class);
            return refundFact("PROCESSING", "wx-refund-1", TRANSACTION_ID, request.outTradeNo(), request.outRefundNo());
        });

        AdminShopScope scope = mock(AdminShopScope.class);
        Long adminId = 999L;
        when(scope.isSuperAdmin(adminId)).thenReturn(true);
        LoginUser loginUser = new LoginUser(); loginUser.setId(adminId);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(loginUser, null, List.of()));
        StoreOrderController controller = new StoreOrderController();
        ReflectionTestUtils.setField(controller, "storeOrderService", adminOrderService);
        ReflectionTestUtils.setField(controller, "adminShopScopes", List.of(scope));
        ReflectionTestUtils.setField(controller, "scopeOrders", orderMapper);
        StoreOrderRefundApplyVO request = new StoreOrderRefundApplyVO();
        request.setId(1L); request.setRefundAmountFen(1000L); request.setRefundReason("整单退款");

        ReflectionTestUtils.setField(controller, "refundLogMapper", refundLogMapper);
        ReflectionTestUtils.setField(controller, "wechatV3RefundMapper", wechatV3RefundMapperForPreview);
        assertTrue(controller.refundApply(request).getData());
        assertTrue(gatewayOutsideTransaction.get());
        assertTrue(secondConnectionAcquiredOrderLock.get());
        verify(gateway, times(1)).refund(any(WechatRefundRequest.class));
        assertEquals("PROCESSING", refundMapper.lockLatestByOrder(ORDER_ID).getStatus());
    }

    @Test
    void drinkCardOrderRefundReturnsItsFrozenOriginalDebitExactlyOnce() {
        assertTrue(refundService.handles(orderMapper.selectById(2L)));
        when(cartInfos.list(any(Wrapper.class))).thenReturn(List.of());
        assertEquals(50L, barAssets.change(BAR_SHOP_ID, USER_ID, BarAssetType.DRINK_CARD, 0L,
                50L, "GRANT", null, "isolated original balance"));
        cardPayments.consume(MALL_SHOP_ID, BAR_SHOP_ID, USER_ID, 11L, CARD_ORDER_ID);
        assertEquals(39L, barAssets.getQty(BAR_SHOP_ID, USER_ID, BarAssetType.DRINK_CARD, 0L));

        refundService.requestFullRefund(CARD_ORDER_ID, java.math.BigDecimal.ZERO);

        assertEquals(50L, barAssets.getQty(BAR_SHOP_ID, USER_ID, BarAssetType.DRINK_CARD, 0L));
        assertEquals(2, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, CARD_ORDER_ID));
        assertEquals("REFUNDED", jdbc.queryForObject("SELECT status FROM bar_order_refund_reservation WHERE order_id=?",
                String.class, CARD_ORDER_ID));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE shop_id=? AND user_id=? "
                + "AND request_id=? AND delta=11", Integer.class, BAR_SHOP_ID, USER_ID,
                "ORDER_REFUND_CARD_V1:" + CARD_ORDER_ID));

        String freeCardOrderId = "free-card-order";
        jdbc.update("INSERT INTO yshop_store_order(id,order_id,uid,paid,status,refund_status,is_system_del,pay_price,pay_type,pay_asset,"
                + "shop_id,drink_card_tenths_payable,drink_card_shop_id,deleted) "
                + "VALUES(3,?,?,1,0,0,0,0.00,'drink_card','DRINK_CARD',?,?,?,0)",
                freeCardOrderId, USER_ID, MALL_SHOP_ID, 0L, BAR_SHOP_ID);
        jdbc.update("INSERT INTO yshop_store_order_cart_info(id,order_id,product_id,number,spec) "
                + "VALUES(2,?,?,1,'large|oat|light-ice')", freeCardOrderId, PRODUCT_ID);
        assertEquals(1, barGrants.onOrderPaid(freeCardOrderId));
        assertEquals(3L, barAssets.getQty(BAR_SHOP_ID, USER_ID, BarAssetType.CHIP, 0L));
        when(cartInfos.list(any(Wrapper.class))).thenReturn(List.of(stockLine(1, PRODUCT_ID, "large|oat|light-ice")));

        refundService.requestFullRefund(freeCardOrderId, java.math.BigDecimal.ZERO);

        assertEquals(2, jdbc.queryForObject("SELECT refund_status FROM yshop_store_order WHERE order_id=?", Integer.class, freeCardOrderId));
        assertEquals(0L, barAssets.getQty(BAR_SHOP_ID, USER_ID, BarAssetType.CHIP, 0L));
        assertEquals(50L, barAssets.getQty(BAR_SHOP_ID, USER_ID, BarAssetType.DRINK_CARD, 0L));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE shop_id=? AND user_id=? "
                + "AND request_id=?", Integer.class, BAR_SHOP_ID, USER_ID, "ORDER_REFUND_CARD_V1:" + freeCardOrderId));
        assertEquals("REFUNDED", jdbc.queryForObject("SELECT status FROM bar_order_refund_reservation WHERE order_id=?",
                String.class, freeCardOrderId));
        verify(products, times(1)).incProductStock(1, PRODUCT_ID, "large,oat,light-ice", 0L, null);
        verify(gateway, never()).refund(any(WechatRefundRequest.class));
    }

    @Test
    void disabledSchedulerDoesNotReadV3TablesOrCallGateway() {
        jdbc.execute("DROP TABLE yshop_order_wechat_v3_payment");
        when(gateway.isEnabled()).thenReturn(false);
        assertDoesNotThrow(paymentService::queryDuePayments);
        assertDoesNotThrow(refundService::queryDueRefunds);
        verify(gateway, never()).query(any(WechatPaymentQuery.class));
        verify(gateway, never()).queryRefund(any(WechatRefundQuery.class));
    }

    @Test
    void prepayRejectsFrozenDeadlineWithLessThanOneMinuteBeforeCreatingIntent() {
        LocalDateTime tooLate = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).minusMinutes(ShopConstants.ORDER_OUTTIME_UNPAY).minusSeconds(30);
        jdbc.update("UPDATE yshop_store_order SET create_time=? WHERE order_id=?",
                java.sql.Timestamp.valueOf(tooLate), ORDER_ID);
        assertThrows(RuntimeException.class, () -> paymentService.prepare(USER_ID, payParam("10.00")));
        verify(gateway, never()).prepay(any(WechatJsapiPayRequest.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_order_wechat_v3_payment", Integer.class));
        assertNull(jdbc.queryForObject("SELECT out_trade_no FROM yshop_store_order WHERE order_id=?", String.class, ORDER_ID));
    }

    @Test
    void ambiguousIntentRetryWithLessThanOneMinuteDoesNotIssueAnotherPrepayRequest() {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenThrow(new IllegalStateException("synthetic prepay timeout"));
        assertThrows(RuntimeException.class, () -> paymentService.prepare(USER_ID, payParam("10.00")));
        WechatV3PaymentDO initial = paymentMapper.getByOrder(ORDER_ID);
        assertEquals("PREPAY_UNKNOWN", initial.getStatus());
        assertNotNull(initial.getOutTradeNo());

        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).withNano(0);
        LocalDateTime createTime = now.minusMinutes(ShopConstants.ORDER_OUTTIME_UNPAY).plusSeconds(30);
        LocalDateTime deadline = createTime.plusMinutes(ShopConstants.ORDER_OUTTIME_UNPAY);
        jdbc.update("UPDATE yshop_store_order SET create_time=? WHERE order_id=?",
                java.sql.Timestamp.valueOf(createTime), ORDER_ID);
        jdbc.update("UPDATE yshop_order_wechat_v3_payment SET expires_at=? WHERE order_id=?",
                java.sql.Timestamp.valueOf(deadline), ORDER_ID);

        assertThrows(RuntimeException.class, () -> paymentService.prepare(USER_ID, payParam("10.00")));

        verify(gateway, times(1)).prepay(any(WechatJsapiPayRequest.class));
        assertEquals("PREPAY_UNKNOWN", paymentMapper.getByOrder(ORDER_ID).getStatus());
        assertEquals(initial.getOutTradeNo(), paymentMapper.getByOrder(ORDER_ID).getOutTradeNo());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM yshop_order_wechat_v3_payment WHERE order_id=?",
                Integer.class, ORDER_ID));
    }

    @Test
    void successfulFactRequiresExactAmountAndCurrency() {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();

        assertThrows(RuntimeException.class, () -> paymentService.applyPaymentFact(new WechatPaymentFact(
                testOutTradeNo, TRANSACTION_ID, APP_ID, MCH_ID, null, null, "SUCCESS", OffsetDateTime.parse(SUCCESS_UTC))));
        assertThrows(RuntimeException.class, () -> paymentService.applyPaymentFact(new WechatPaymentFact(
                testOutTradeNo, TRANSACTION_ID, APP_ID, MCH_ID, 999L, "CNY", "SUCCESS", OffsetDateTime.parse(SUCCESS_UTC))));
        assertThrows(RuntimeException.class, () -> paymentService.applyPaymentFact(new WechatPaymentFact(
                testOutTradeNo, TRANSACTION_ID, APP_ID, MCH_ID, 1000L, null, "SUCCESS", OffsetDateTime.parse(SUCCESS_UTC))));

        assertEquals("WAITING_PAYMENT", paymentMapper.getByOrder(ORDER_ID).getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
    }

    @Test
    void userCancellationQueriesClosesAndRequeriesOutsideTransactionThenReleasesOnce() throws Exception {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        WechatPaymentFact notPay = paymentFact("NOTPAY", null, null);
        WechatPaymentFact closed = paymentFact("CLOSED", null, null);
        when(gateway.query(any(WechatPaymentQuery.class))).thenReturn(notPay, closed);
        AtomicBoolean closeOutsideTransaction = new AtomicBoolean();
        AtomicBoolean secondConnectionAcquiredOrderLock = new AtomicBoolean();
        doAnswer(invocation -> {
            closeOutsideTransaction.set(!TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals(0, jdbc.queryForObject("SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
            try (java.sql.Connection connection = dataSource.getConnection()) {
                connection.setAutoCommit(false);
                try (java.sql.PreparedStatement statement = connection.prepareStatement(
                        "SELECT id FROM yshop_store_order WHERE order_id=? FOR UPDATE")) {
                    statement.setQueryTimeout(3);
                    statement.setString(1, ORDER_ID);
                    try (java.sql.ResultSet result = statement.executeQuery()) {
                        assertTrue(result.next());
                    }
                }
                connection.rollback();
                secondConnectionAcquiredOrderLock.set(true);
            }
            return null;
        }).when(gateway).close(any(WechatPaymentQuery.class));

        appStoreOrderService.cancelOrder(ORDER_ID, USER_ID);

        assertTrue(closeOutsideTransaction.get());
        assertTrue(secondConnectionAcquiredOrderLock.get());
        verify(gateway, times(2)).query(new WechatPaymentQuery(APP_ID, MCH_ID, testOutTradeNo));
        verify(gateway, times(1)).close(new WechatPaymentQuery(APP_ID, MCH_ID, testOutTradeNo));
        assertEquals("CLOSED", paymentMapper.getByOrder(ORDER_ID).getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT cancel_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals(0, jdbc.queryForObject("SELECT deleted FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        verify(products, times(2)).incProductStock(anyInt(), eq(PRODUCT_ID), anyString(), eq(0L), isNull());
        verify(coupons, times(1)).updateById(any(CouponUserDO.class));
        assertEquals("CLOSED", paymentService.paymentStatus(ORDER_ID, USER_ID).get("state"));

        paymentService.applyPaymentFact(closed);
        verify(products, times(2)).incProductStock(anyInt(), eq(PRODUCT_ID), anyString(), eq(0L), isNull());
        verify(coupons, times(1)).updateById(any(CouponUserDO.class));
        assertThrows(RuntimeException.class, () -> paymentService.paymentStatus(ORDER_ID, USER_ID + 1));
    }

    @Test
    void schedulerClosesExpiredNotPayOrderOnlyAfterQueryAndUsesFrozenMerchantNumber() {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        setPaymentExpired();
        when(gateway.query(any(WechatPaymentQuery.class))).thenReturn(paymentFact("NOTPAY"), paymentFact("CLOSED"));
        AtomicBoolean closeOutsideTransaction = new AtomicBoolean();
        doAnswer(invocation -> {
            closeOutsideTransaction.set(!TransactionSynchronizationManager.isActualTransactionActive());
            WechatPaymentQuery request = invocation.getArgument(0, WechatPaymentQuery.class);
            assertEquals(testOutTradeNo, request.outTradeNo());
            return null;
        }).when(gateway).close(any(WechatPaymentQuery.class));

        paymentService.queryDuePayments();

        assertTrue(closeOutsideTransaction.get());
        verify(gateway, times(2)).query(new WechatPaymentQuery(APP_ID, MCH_ID, testOutTradeNo));
        verify(gateway, times(1)).close(new WechatPaymentQuery(APP_ID, MCH_ID, testOutTradeNo));
        assertEquals("CLOSED", paymentMapper.getByOrder(ORDER_ID).getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT cancel_status FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals(0, jdbc.queryForObject("SELECT deleted FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        verify(products, times(2)).incProductStock(anyInt(), eq(PRODUCT_ID), anyString(), eq(0L), isNull());
        verify(coupons, times(1)).updateById(any(CouponUserDO.class));
    }

    @Test
    void successCallbackWinningDuringRemoteClosePreventsStockAndCouponRestoration() throws Exception {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        WechatPaymentFact notPay = paymentFact("NOTPAY");
        WechatPaymentFact success = paymentFact("SUCCESS");
        when(gateway.query(any(WechatPaymentQuery.class))).thenReturn(notPay, success);
        CountDownLatch closeStarted = new CountDownLatch(1);
        CountDownLatch callbackCommitted = new CountDownLatch(1);
        doAnswer(invocation -> {
            closeStarted.countDown();
            assertTrue(callbackCommitted.await(10, TimeUnit.SECONDS));
            return null;
        }).when(gateway).close(any(WechatPaymentQuery.class));

        ExecutorService workers = Executors.newSingleThreadExecutor();
        try {
            Future<?> cancel = workers.submit(() -> appStoreOrderService.cancelOrder(ORDER_ID, USER_ID));
            assertTrue(closeStarted.await(10, TimeUnit.SECONDS));
            paymentService.applyPaymentFact(success);
            callbackCommitted.countDown();
            assertThrows(java.util.concurrent.ExecutionException.class, () -> cancel.get(20, TimeUnit.SECONDS));
        } finally {
            callbackCommitted.countDown();
            workers.shutdownNow();
            assertTrue(workers.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertEquals("PAID", paymentMapper.getByOrder(ORDER_ID).getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals(0, jdbc.queryForObject("SELECT deleted FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        verify(products, never()).incProductStock(anyInt(), anyLong(), anyString(), anyLong(), any());
        verify(coupons, never()).updateById(any(CouponUserDO.class));
    }

    @Test
    void unknownAfterCloseKeepsOriginalOrderAndAssetsFrozenForRetry() {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        when(gateway.query(any(WechatPaymentQuery.class))).thenReturn(paymentFact("NOTPAY"), paymentFact("USERPAYING"));

        assertThrows(RuntimeException.class, () -> appStoreOrderService.cancelOrder(ORDER_ID, USER_ID));

        assertEquals("WAITING_PAYMENT", paymentMapper.getByOrder(ORDER_ID).getStatus());
        assertEquals(0, jdbc.queryForObject("SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals(0, jdbc.queryForObject("SELECT deleted FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        verify(gateway, times(1)).close(any(WechatPaymentQuery.class));
        verify(products, never()).incProductStock(anyInt(), anyLong(), anyString(), anyLong(), any());
        verify(coupons, never()).updateById(any(CouponUserDO.class));
    }

    @Test
    void closedFactCannotDowngradePaidPaymentWhenPaidOrderWasLogicallyDeleted() throws Exception {
        payOrderWithV3Success();
        jdbc.update("UPDATE yshop_store_order SET deleted=1 WHERE order_id=?", ORDER_ID);

        assertThrows(RuntimeException.class, () -> paymentService.applyPaymentFact(paymentFact("CLOSED")));

        assertEquals("PAID", paymentMapper.getByOrder(ORDER_ID).getStatus());
        assertEquals(1, jdbc.queryForObject("SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, ORDER_ID));
        assertEquals("PAID", paymentService.paymentStatus(ORDER_ID, USER_ID).get("state"));
        verify(products, never()).incProductStock(anyInt(), anyLong(), anyString(), anyLong(), any());
        verify(coupons, never()).updateById(any(CouponUserDO.class));
    }

    @Test
    void closedRecoveryProofRequiresAnUnpaidOriginalOrder() throws Exception {
        payOrderWithV3Success();
        jdbc.update("UPDATE yshop_store_order SET deleted=1 WHERE order_id=?", ORDER_ID);
        // Fault-inject an inconsistent local terminal row: paid orders must never be presented as cancelled.
        jdbc.update("UPDATE yshop_order_wechat_v3_payment SET status='CLOSED' WHERE order_id=?", ORDER_ID);

        assertEquals("PENDING", paymentService.paymentStatus(ORDER_ID, USER_ID).get("state"));
    }

    @Test
    void closedFactWithMissingOriginalOrderGoesToManualReviewInsteadOfClaimingClosed() {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        jdbc.update("DELETE FROM yshop_store_order WHERE order_id=?", ORDER_ID);

        assertDoesNotThrow(() -> paymentService.applyPaymentFact(paymentFact("CLOSED")));

        assertEquals("MANUAL_REVIEW_REQUIRED", paymentMapper.getByOrder(ORDER_ID).getStatus());
        assertEquals("CLOSED_ORDER_MISSING", paymentMapper.getByOrder(ORDER_ID).getLastErrorCode());
        verify(products, never()).incProductStock(anyInt(), anyLong(), anyString(), anyLong(), any());
        verify(coupons, never()).updateById(any(CouponUserDO.class));
    }

    private void assertDisposableDatasource() {
        try (java.sql.Connection connection = dataSource.getConnection()) {
            String url = connection.getMetaData().getURL();
            if (url != null && (url.startsWith("jdbc:h2:mem:wechatv3;")
                    || url.equals("jdbc:h2:mem:wechatv3"))) return;
            if (url != null) {
                Matcher matcher = MYSQL_AUDIT_URL.matcher(url);
                if (matcher.matches()) {
                    int port = Integer.parseInt(matcher.group(1));
                    if (port >= 49152 && port <= 65535 && port != 3306 && port != 48081) return;
                }
            }
        } catch (Exception ignored) {
            // Fail closed below without echoing datasource metadata or credentials.
        }
        throw new IllegalStateException("Wechat V3 integration test datasource is not an approved disposable target");
    }

    private void payOrderWithV3Success() throws Exception {
        when(gateway.prepay(any(WechatJsapiPayRequest.class))).thenReturn(
                new WechatJsapiPayParameters(APP_ID, "1761712496", "n", "prepay_id=x", "RSA", "s"));
        paymentService.prepare(USER_ID, payParam("10.00"));
        testOutTradeNo = paymentMapper.getByOrder(ORDER_ID).getOutTradeNo();
        SignedCallbackGateway parser = signedCallbackGateway();
        paymentService.applyPaymentFact(parser.gateway.parsePaymentNotification(
                parser.notice(paymentResource("SUCCESS", 1000), "payment")));
    }

    private WechatPaymentFact paymentFact(String state) {
        return paymentFact(state, 1000L, "CNY");
    }

    private WechatPaymentFact paymentFact(String state, Long totalFen, String currency) {
        boolean success = "SUCCESS".equals(state);
        return new WechatPaymentFact(testOutTradeNo, success ? TRANSACTION_ID : null, APP_ID, MCH_ID,
                totalFen, currency, state, success ? OffsetDateTime.parse(SUCCESS_UTC) : null);
    }

    private void setPaymentExpired() {
        LocalDateTime expiredAt = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).minusSeconds(1);
        jdbc.update("UPDATE yshop_order_wechat_v3_payment SET expires_at=?,next_query_at=? WHERE order_id=?",
                java.sql.Timestamp.valueOf(expiredAt), java.sql.Timestamp.valueOf(expiredAt), ORDER_ID);
    }

    private StoreOrderCartInfoDO stockLine(int number, Long productId, String spec) {
        StoreOrderCartInfoDO line = new StoreOrderCartInfoDO();
        line.setNumber(number); line.setProductId(productId); line.setSpec(spec);
        return line;
    }

    private AppPayParam payParam(String amount) {
        AppPayParam param = new AppPayParam();
        param.setUni(ORDER_ID); param.setPaytype("weixin"); param.setFrom("routine");
        param.setConfirmedPayPrice(new java.math.BigDecimal(amount));
        return param;
    }

    private SignedCallbackGateway signedCallbackGateway() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair keys = generator.generateKeyPair();
        NotificationConfig config = new RSAPublicKeyNotificationConfig.Builder()
                .publicKey(keys.getPublic()).publicKeyId(KEY_ID).apiV3Key(API_V3_KEY).build();
        WechatV3Properties properties = new WechatV3Properties();
        properties.setEnabled(true); properties.setAppId(APP_ID); properties.setMerchantId(MCH_ID);
        properties.setPublicKeyId(KEY_ID); properties.setNotifyBaseUrl("https://shangshui.online");
        NotificationParser parser = new NotificationParser(config);
        return new SignedCallbackGateway(new WechatV3GatewayImpl(properties, callbackClock(), null, null, parser), keys);
    }

    private String paymentResource(String state, long total) {
        return "{\"appid\":\"" + APP_ID + "\",\"mchid\":\"" + MCH_ID
                + "\",\"out_trade_no\":\"" + testOutTradeNo + "\",\"transaction_id\":\"" + TRANSACTION_ID
                + "\",\"trade_state\":\"" + state + "\",\"success_time\":\"" + SUCCESS_UTC
                + "\",\"amount\":{\"total\":" + total + ",\"payer_total\":700,\"currency\":\"CNY\"}}";
    }

    private String refundResource(String outRefundNo, String transactionId) {
        return refundResource(outRefundNo, transactionId, "SUCCESS");
    }

    private String refundResource(String outRefundNo, String transactionId, String status) {
        return "{\"mchid\":\"" + MCH_ID + "\",\"refund_id\":\"wx-refund-1\",\"out_refund_no\":\"" + outRefundNo
                + "\",\"transaction_id\":\"" + transactionId + "\",\"out_trade_no\":\"" + testOutTradeNo
                + "\",\"success_time\":\"" + SUCCESS_UTC + "\",\"refund_status\":\"" + status + "\",\"amount\":{"
                + "\"total\":1000,\"refund\":1000,\"currency\":\"CNY\"}}";
    }

    private String refundResource(String outRefundNo, String transactionId, String status, String refundId, long refundFen) {
        return "{\"mchid\":\"" + MCH_ID + "\",\"refund_id\":\"" + refundId + "\",\"out_refund_no\":\"" + outRefundNo
                + "\",\"transaction_id\":\"" + transactionId + "\",\"out_trade_no\":\"" + testOutTradeNo
                + "\",\"success_time\":\"" + SUCCESS_UTC + "\",\"refund_status\":\"" + status + "\",\"amount\":{"
                + "\"total\":1000,\"refund\":" + refundFen + ",\"currency\":\"CNY\"}}";
    }

    private WechatRefundFact refundFact(String status, String refundId, String txId, String tradeNo, String refundNo) {
        return refundFact(status, refundId, txId, tradeNo, refundNo, 1000L, 1000L);
    }

    private WechatRefundFact refundFact(String status, String refundId, String txId, String tradeNo, String refundNo,
                                        long refundAmountFen, long amountTotalFen) {
        return new WechatRefundFact(tradeNo, refundNo, refundId, txId, APP_ID, MCH_ID, refundAmountFen, amountTotalFen,
                "CNY", status, "SUCCESS".equals(status) ? OffsetDateTime.parse(SUCCESS_UTC) : null);
    }

    private Clock callbackClock() { return Clock.fixed(Instant.parse("2026-10-29T04:34:56Z"), ZoneOffset.UTC); }

    private static String sha256Hex(String value) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    private String encryptedEnvelope(String resource, String kind) throws Exception {
        String nonce = "123456789012";
        String aad = "payment".equals(kind) ? "transaction" : "";
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(API_V3_KEY.getBytes(StandardCharsets.UTF_8), "AES"),
                new GCMParameterSpec(128, nonce.getBytes(StandardCharsets.UTF_8)));
        if (!aad.isEmpty()) cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
        String encrypted = Base64.getEncoder().encodeToString(cipher.doFinal(resource.getBytes(StandardCharsets.UTF_8)));
        return "{\"id\":\"synthetic-event\",\"create_time\":\"" + NOW + "\",\"event_type\":\""
                + ("payment".equals(kind) ? "TRANSACTION.SUCCESS" : "REFUND.SUCCESS")
                + "\",\"resource_type\":\"encrypt-resource\",\"resource\":{\"algorithm\":\"AEAD_AES_256_GCM\","
                + "\"ciphertext\":\"" + encrypted + "\",\"original_type\":\""
                + ("payment".equals(kind) ? "transaction" : "refund") + "\",\"associated_data\":\"" + aad
                + "\",\"nonce\":\"" + nonce + "\"}}";
    }

    private WechatV3NotificationRequest sign(KeyPair keys, String body) throws Exception {
        String timestamp = Long.toString(callbackClock().instant().getEpochSecond());
        String nonce = "signed-notice-1";
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keys.getPrivate());
        signer.update((timestamp + "\n" + nonce + "\n" + body + "\n").getBytes(StandardCharsets.UTF_8));
        return new WechatV3NotificationRequest(body, timestamp, nonce, KEY_ID,
                Base64.getEncoder().encodeToString(signer.sign()), "WECHATPAY2-SHA256-RSA2048");
    }

    private void await(CountDownLatch start) {
        try { assertTrue(start.await(5, TimeUnit.SECONDS)); }
        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); throw new IllegalStateException(interrupted); }
    }

    private final class SignedCallbackGateway {
        private final WechatV3Gateway gateway;
        private final KeyPair keys;

        private SignedCallbackGateway(WechatV3Gateway gateway, KeyPair keys) {
            this.gateway = gateway;
            this.keys = keys;
        }

        private WechatV3NotificationRequest notice(String resource, String kind) throws Exception {
            return sign(keys, encryptedEnvelope(resource, kind));
        }
    }
}
