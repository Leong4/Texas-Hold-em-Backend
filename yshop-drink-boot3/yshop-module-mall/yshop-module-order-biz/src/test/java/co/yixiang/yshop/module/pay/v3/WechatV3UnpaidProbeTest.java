package co.yixiang.yshop.module.pay.v3;

import co.yixiang.yshop.framework.common.constant.ShopConstants;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.order.controller.app.order.param.AppPayParam;
import co.yixiang.yshop.module.order.dal.dataobject.storeorder.WechatV3PaymentDO;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.StoreOrderMapper;
import co.yixiang.yshop.module.order.dal.mysql.storeorder.WechatV3OrderPaymentMapper;
import co.yixiang.yshop.module.order.service.storeorder.AppStoreOrderService;
import co.yixiang.yshop.module.order.service.storeorder.WechatV3OrderPaymentService;
import co.yixiang.yshop.module.pay.v3.api.WechatJsapiPayRequest;
import co.yixiang.yshop.module.pay.v3.api.WechatJsapiPayParameters;
import co.yixiang.yshop.module.pay.v3.api.WechatMerchantIdentity;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentFact;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentQuery;
import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Explicitly armed live probe. It uses a disposable MySQL datasource and the
 * production order service plus the official WeChat SDK adapter; ordinary test
 * runs skip before any table or network operation.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE,
        classes = WechatV3OrderPaymentRefundIntegrationTest.TestApplication.class)
@ActiveProfiles("unit-test")
@Import({
        WechatV3OrderPaymentService.class,
        WechatV3OrderPaymentRefundIntegrationTest.MapperConfig.class,
        WechatV3UnpaidProbeTest.ProbeConfiguration.class
})
@TestPropertySource(properties = {
        "spring.sql.init.mode=never",
        "yshop.info.base-package=co.yixiang.yshop.module.order",
        "yshop.tenant.enable=false",
        "logging.level.com.wechat.pay.java=OFF"
})
class WechatV3UnpaidProbeTest {

    private static final String FORMAL_APP_ID = "wx834927bdc3a49fac";
    private static final long PROBE_UID = 987654321L;
    private static final long PROBE_ORDER_ROW_ID = 987654321L;
    private static final Pattern DISPOSABLE_MYSQL_URL = Pattern.compile(
            "jdbc:mysql://127\\.0\\.0\\.1:(\\d{1,5})/wechat_v3_probe(?:\\?.*)?");
    private static final String OFFLINE_MCH_ID = "probe-mch";
    private static final String OFFLINE_OPENID = "offline-probe-openid";
    private static final ObjectMapper JSON = new ObjectMapper();

    @Autowired
    private WechatV3OrderPaymentService paymentService;
    @Autowired
    private StoreOrderMapper orderMapper;
    @Autowired
    private WechatV3OrderPaymentMapper paymentMapper;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private WechatV3Gateway gateway;
    @MockitoBean
    private MemberUserApi memberUserApi;
    @MockitoBean
    private AppStoreOrderService appStoreOrderService;
    @TempDir
    private Path tempDirectory;

    @DynamicPropertySource
    static void probeProperties(DynamicPropertyRegistry properties) {
        boolean liveProbe = "1".equals(System.getenv("WECHAT_V3_PROBE_RUN"));
        String h2Url = "jdbc:h2:mem:wechatv3probeoffline;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=VALUE;DB_CLOSE_DELAY=-1;";
        properties.add("spring.datasource.url", () -> liveProbe
                ? System.getProperty("wechat.v3.audit.jdbc-url", h2Url) : h2Url);
        properties.add("spring.datasource.driver-class-name", () -> liveProbe
                ? System.getProperty("wechat.v3.audit.driver-class-name", "org.h2.Driver") : "org.h2.Driver");
        properties.add("spring.datasource.username", () -> liveProbe
                ? System.getProperty("wechat.v3.audit.jdbc-user", "sa") : "sa");
        properties.add("spring.datasource.password", () -> liveProbe
                ? System.getProperty("wechat.v3.audit.jdbc-password", "") : "");
        properties.add("yshop.pay.wechat-v3.notify-base-url", () -> "https://shangshui.online");
    }

    @Test
    void prepareQueryNotPayCloseAndConfirmClosedUsingTheSameMerchantNumber() {
        Assumptions.assumeTrue("1".equals(System.getenv("WECHAT_V3_PROBE_RUN")),
                "live unpaid probe is not armed");

        String openid = requiredEnvironment("WECHAT_V3_PROBE_OPENID");
        Path statePath = Path.of(requiredEnvironment("WECHAT_V3_PROBE_STATE_FILE"));
        assertEquals(true, gateway.isEnabled());
        assertDisposableDatasource();

        ProbeState state = ProbeStateFile.read(statePath);
        assertEquals(1, state.amountFen());
        if (isBlocked(state.stage())) return;

        String appId = requiredEnvironment("YSHOP_MP_APP_ID");
        String mchId = requiredEnvironment("YSHOP_WECHATPAY_MERCHANT_ID");
        assertEquals(FORMAL_APP_ID, appId);
        when(memberUserApi.getVerifiedRoutineOpenId(PROBE_UID)).thenReturn(openid);
        doAnswer(invocation -> {
            jdbc.update("UPDATE yshop_store_order SET deleted=1 WHERE order_id=?",
                    invocation.getArgument(0, String.class));
            return null;
        }).when(appStoreOrderService).cancelOrderAfterWechatV3Closed(anyString(), any());

        createProbeOrderTables();
        seedProbeOrder(state, appId, mchId, openid);

        if ("NEW".equals(state.stage())) {
            try {
                paymentService.prepare(PROBE_UID, payParam(state.orderId()));
            } catch (RuntimeException ignored) {
                // The state recorder classifies APPID_MCHID_NOT_MATCH and ambiguity.
            }
            state = ProbeStateFile.read(statePath);
            if (isBlockedOrUnknown(state.stage())) return;
        }

        if ("CLOSED".equals(state.stage())) {
            requeryPreviouslyClosed(state);
            return;
        }

        try {
            paymentService.cancelPendingOrder(state.orderId(), PROBE_UID);
        } catch (RuntimeException ignored) {
            // Remote payment state and ambiguity are recorded without exception details.
        }

        state = ProbeStateFile.read(statePath);
        if (isBlockedOrUnknown(state.stage())) return;
        assertEquals("CLOSED", state.stage(), "remote payment did not reach confirmed CLOSED");
        WechatV3PaymentDO payment = paymentMapper.getByOrder(state.orderId());
        assertNotNull(payment);
        assertEquals("CLOSED", payment.getStatus());
        assertEquals(1L, payment.getAmountFen());
        assertEquals(0, jdbc.queryForObject(
                "SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, state.orderId()));
        assertEquals(1, jdbc.queryForObject(
                "SELECT deleted FROM yshop_store_order WHERE order_id=?", Integer.class, state.orderId()));
        assertEquals("CLOSED", paymentService.paymentStatus(state.orderId(), PROBE_UID).get("state"));
    }

    @Test
    void actualOrderServiceClosesTheSameNotPayIntentWithOfflineFakeGateway() {
        Assumptions.assumeFalse("1".equals(System.getenv("WECHAT_V3_PROBE_RUN")),
                "offline fake-gateway flow is isolated from the explicitly armed live probe");
        createProbeOrderTables();

        String orderId = "P" + UUID.randomUUID().toString().replace("-", "").substring(0, 31);
        long rowId = System.currentTimeMillis();
        LocalDateTime created = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).minusMinutes(1);
        jdbc.update("INSERT INTO yshop_store_order(id,order_id,uid,paid,status,refund_status,is_system_del,"
                        + "pay_price,pay_type,pay_asset,shop_id,create_time,deleted) "
                        + "VALUES(?,?,?,0,0,0,0,0.01,'','CASH',1,?,0)",
                rowId, orderId, PROBE_UID, Timestamp.valueOf(created));
        when(memberUserApi.getVerifiedRoutineOpenId(PROBE_UID)).thenReturn(OFFLINE_OPENID);
        doAnswer(invocation -> {
            jdbc.update("UPDATE yshop_store_order SET deleted=1 WHERE order_id=?",
                    invocation.getArgument(0, String.class));
            return null;
        }).when(appStoreOrderService).cancelOrderAfterWechatV3Closed(anyString(), any());

        FakeGateway fakeGateway = new FakeGateway();
        WechatV3OrderPaymentService offlineService = new WechatV3OrderPaymentService(
                fakeGateway, orderMapper, paymentMapper, memberUserApi, appStoreOrderService,
                transactionManager, 1_000L);

        Map<String, Object> response = offlineService.prepare(PROBE_UID, payParam(orderId));
        assertEquals(3, response.get("payment_version"));
        assertEquals("JSAPI", response.get("trade_type"));
        WechatV3PaymentDO prepared = paymentMapper.getByOrder(orderId);
        assertNotNull(prepared);
        assertEquals(1L, prepared.getAmountFen());
        assertEquals("WAITING_PAYMENT", prepared.getStatus());

        offlineService.cancelPendingOrder(orderId, PROBE_UID);

        assertEquals(List.of("prepay", "query:NOTPAY", "close", "query:CLOSED"), fakeGateway.calls);
        assertEquals(4, fakeGateway.outTradeNumbers.size());
        assertTrue(fakeGateway.outTradeNumbers.stream().allMatch(prepared.getOutTradeNo()::equals));
        assertEquals(0, fakeGateway.refundCalls);
        WechatV3PaymentDO closed = paymentMapper.getByOrder(orderId);
        assertEquals("CLOSED", closed.getStatus());
        assertEquals(1L, closed.getAmountFen());
        assertEquals(0, jdbc.queryForObject(
                "SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, orderId));
        assertEquals(1, jdbc.queryForObject(
                "SELECT deleted FROM yshop_store_order WHERE order_id=?", Integer.class, orderId));
        assertEquals("CLOSED", offlineService.paymentStatus(orderId, PROBE_UID).get("state"));
    }

    @Test
    void ambiguousPrepayRetryKeepsTheOriginalOutTradeNumber() {
        Assumptions.assumeFalse("1".equals(System.getenv("WECHAT_V3_PROBE_RUN")),
                "offline fake-gateway flow is isolated from the explicitly armed live probe");
        createProbeOrderTables();

        String orderId = "P" + UUID.randomUUID().toString().replace("-", "").substring(0, 31);
        long rowId = System.currentTimeMillis();
        LocalDateTime created = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).minusMinutes(1);
        jdbc.update("INSERT INTO yshop_store_order(id,order_id,uid,paid,status,refund_status,is_system_del,"
                        + "pay_price,pay_type,pay_asset,shop_id,create_time,deleted) "
                        + "VALUES(?,?,?,0,0,0,0,0.01,'','CASH',1,?,0)",
                rowId, orderId, PROBE_UID, Timestamp.valueOf(created));
        when(memberUserApi.getVerifiedRoutineOpenId(PROBE_UID)).thenReturn(OFFLINE_OPENID);

        FakeGateway fakeGateway = new FakeGateway(1);
        WechatV3OrderPaymentService offlineService = new WechatV3OrderPaymentService(
                fakeGateway, orderMapper, paymentMapper, memberUserApi, appStoreOrderService,
                transactionManager, 1_000L);

        assertThrows(RuntimeException.class, () -> offlineService.prepare(PROBE_UID, payParam(orderId)));
        WechatV3PaymentDO uncertain = paymentMapper.getByOrder(orderId);
        assertNotNull(uncertain);
        assertEquals("PREPAY_UNKNOWN", uncertain.getStatus());

        offlineService.prepare(PROBE_UID, payParam(orderId));
        WechatV3PaymentDO recovered = paymentMapper.getByOrder(orderId);
        assertEquals(uncertain.getOutTradeNo(), recovered.getOutTradeNo());
        assertEquals("WAITING_PAYMENT", recovered.getStatus());
        assertEquals(List.of("prepay:UNKNOWN", "prepay"), fakeGateway.calls);
        assertTrue(fakeGateway.outTradeNumbers.stream().allMatch(uncertain.getOutTradeNo()::equals));
        assertEquals(0, fakeGateway.refundCalls);
    }

    @Test
    void recordingAdapterBlocksFundAndOtherStatesBeforeOrderConvergence() throws IOException {
        Assumptions.assumeFalse("1".equals(System.getenv("WECHAT_V3_PROBE_RUN")),
                "offline fake-gateway flow is isolated from the explicitly armed live probe");
        createProbeOrderTables();
        when(memberUserApi.getVerifiedRoutineOpenId(PROBE_UID)).thenReturn(OFFLINE_OPENID);
        String identitySha256 = ProbeStateFile.sha256(FORMAL_APP_ID + "|" + OFFLINE_MCH_ID);

        for (String remoteState : List.of("SUCCESS", "REFUND", "USERPAYING")) {
            String orderId = "P" + UUID.randomUUID().toString().replace("-", "").substring(0, 30);
            String outTradeNo = "R" + UUID.randomUUID().toString().replace("-", "").substring(0, 31);
            Path statePath = tempDirectory.resolve("state-" + remoteState + ".json");
            seedPendingIntent(orderId, outTradeNo);
            ProbeStateFile.writeInitial(statePath, orderId, outTradeNo, identitySha256);

            FakeGateway remote = new FakeGateway(remoteState);
            WechatV3Gateway recording = recordingGateway(remote, statePath, identitySha256);
            WechatV3OrderPaymentService isolatedService = new WechatV3OrderPaymentService(
                    recording, orderMapper, paymentMapper, memberUserApi, appStoreOrderService,
                    transactionManager, 1_000L);
            isolatedService.prepare(PROBE_UID, payParam(orderId));

            assertThrows(RuntimeException.class, () -> isolatedService.cancelPendingOrder(orderId, PROBE_UID));

            ProbeState blocked = ProbeStateFile.read(statePath, identitySha256);
            assertEquals("SUCCESS".equals(remoteState) || "REFUND".equals(remoteState)
                    ? "BLOCKED_FUNDS_STATE" : "BLOCKED_NON_NOTPAY", blocked.stage());
            assertEquals(remoteState, blocked.lastRemoteState());
            WechatV3PaymentDO payment = paymentMapper.getByOrder(orderId);
            assertEquals("WAITING_PAYMENT", payment.getStatus());
            assertEquals(List.of("prepay", "query:" + remoteState), remote.calls);
            assertEquals(2, remote.outTradeNumbers.size());
            assertTrue(remote.outTradeNumbers.stream().allMatch(outTradeNo::equals));
            assertEquals(0, remote.refundCalls);
            assertEquals(0, jdbc.queryForObject(
                    "SELECT paid FROM yshop_store_order WHERE order_id=?", Integer.class, orderId));
            assertEquals(0, jdbc.queryForObject(
                    "SELECT deleted FROM yshop_store_order WHERE order_id=?", Integer.class, orderId));
            verify(appStoreOrderService, never()).paySuccessNoticeV3(anyString(), any());
            verify(appStoreOrderService, never()).cancelOrderAfterWechatV3Closed(anyString(), any());
        }
    }

    @Test
    void recordingGatewayKeepsRedactedUnpaidSequenceWithoutPayerOrTradeIdentifiers() throws IOException {
        Assumptions.assumeFalse("1".equals(System.getenv("WECHAT_V3_PROBE_RUN")));
        createProbeOrderTables();
        when(memberUserApi.getVerifiedRoutineOpenId(PROBE_UID)).thenReturn(OFFLINE_OPENID);
        doAnswer(invocation -> {
            jdbc.update("UPDATE yshop_store_order SET deleted=1 WHERE order_id=?",
                    invocation.getArgument(0, String.class));
            return null;
        }).when(appStoreOrderService).cancelOrderAfterWechatV3Closed(anyString(), any());
        String orderId = "P" + UUID.randomUUID().toString().replace("-", "").substring(0, 30);
        String tradeNo = "R" + UUID.randomUUID().toString().replace("-", "").substring(0, 31);
        String identity = ProbeStateFile.sha256(FORMAL_APP_ID + "|" + OFFLINE_MCH_ID);
        Path statePath = tempDirectory.resolve("redacted-state.json");
        seedPendingIntent(orderId, tradeNo);
        ProbeStateFile.writeInitial(statePath, orderId, tradeNo, identity);
        FakeGateway remote = new FakeGateway();
        WechatV3OrderPaymentService service = new WechatV3OrderPaymentService(
                recordingGateway(remote, statePath, identity), orderMapper, paymentMapper,
                memberUserApi, appStoreOrderService, transactionManager, 1_000L);
        service.prepare(PROBE_UID, payParam(orderId));
        service.cancelPendingOrder(orderId, PROBE_UID);
        Path audit = ProbeStateFile.auditPath(statePath);
        List<JsonNode> events = new ArrayList<>();
        for (String line : Files.readAllLines(audit)) events.add(JSON.readTree(line));
        assertEquals(List.of("PREPAY_REQUESTED", "PREPAY_SENT", "WAIT_FOR_PAY",
                "CLOSE_REQUESTED", "CLOSE_SENT", "CLOSED"),
                events.stream().map(x -> x.path("stage").asText()).toList());
        assertEquals("NOTPAY", events.get(2).path("remote_state").asText());
        assertEquals("CLOSED", events.get(5).path("remote_state").asText());
        for (JsonNode event : events) {
            assertEquals(9, event.size());
            assertEquals(1, event.path("frozen_amount_fen").asInt());
            assertEquals("CNY", event.path("currency").asText());
            assertEquals(ProbeStateFile.sha256(tradeNo), event.path("out_trade_no_sha256").asText());
        }
        String text = Files.readString(audit);
        assertTrue(!text.contains(orderId) && !text.contains(tradeNo) && !text.contains(OFFLINE_OPENID));
        assertTrue(Files.getPosixFilePermissions(audit).stream().noneMatch(x ->
                x.name().startsWith("GROUP_") || x.name().startsWith("OTHERS_")));
        assertEquals(0, remote.refundCalls);
        verify(appStoreOrderService, never()).paySuccessNoticeV3(anyString(), any());
    }

    @Test
    void recordingGatewayRejectsEvidenceSymlinksWithoutChangingTheirTargets() throws IOException {
        String identity = ProbeStateFile.sha256(FORMAL_APP_ID + "|" + OFFLINE_MCH_ID);
        for (boolean targetExists : List.of(false, true)) {
            Path statePath = tempDirectory.resolve("link-state-" + targetExists + ".json");
            String orderId = "P" + UUID.randomUUID().toString().replace("-", "").substring(0, 30);
            String tradeNo = "R" + UUID.randomUUID().toString().replace("-", "").substring(0, 31);
            ProbeStateFile.writeInitial(statePath, orderId, tradeNo, identity);
            Path target = tempDirectory.resolve("audit-target-" + targetExists);
            if (targetExists) Files.writeString(target, "synthetic-original");
            Path audit = ProbeStateFile.auditPath(statePath);
            Files.createSymbolicLink(audit, target);
            assertThrows(IllegalStateException.class, () -> ProbeStateFile.writeTransition(
                    statePath, "PREPAY_REQUESTED", null, identity));
            assertTrue(Files.isSymbolicLink(audit));
            if (targetExists) assertEquals("synthetic-original", Files.readString(target));
            else assertTrue(!Files.exists(target));
        }
    }

    private void seedPendingIntent(String orderId, String outTradeNo) {
        LocalDateTime created = LocalDateTime.now(ZoneId.of("Asia/Shanghai"))
                .truncatedTo(ChronoUnit.MILLIS).minusMinutes(1);
        LocalDateTime expiresAt = created.plusMinutes(ShopConstants.ORDER_OUTTIME_UNPAY);
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"))
                .truncatedTo(ChronoUnit.MILLIS);
        long rowId = Math.abs(System.nanoTime());
        jdbc.update("INSERT INTO yshop_store_order(id,order_id,uid,paid,status,refund_status,is_system_del,"
                        + "pay_price,pay_type,pay_asset,shop_id,create_time,out_trade_no,deleted) "
                        + "VALUES(?,?,?,0,0,0,0,0.01,'weixin','CASH',1,?,?,0)",
                rowId, orderId, PROBE_UID, Timestamp.valueOf(created), "WV3:" + outTradeNo);
        jdbc.update("INSERT INTO yshop_order_wechat_v3_payment(order_id,out_trade_no,app_id,mch_id,"
                        + "payer_openid_hash,amount_fen,currency,status,expires_at,next_query_at,query_attempts) "
                        + "VALUES(?,?,?,?,?,1,'CNY','PREPAY_REQUESTED',?,?,0)",
                orderId, outTradeNo, FORMAL_APP_ID, OFFLINE_MCH_ID, openidHash(OFFLINE_OPENID),
                Timestamp.valueOf(expiresAt), Timestamp.valueOf(now));
    }

    private void requeryPreviouslyClosed(ProbeState state) {
        WechatPaymentFact fact;
        try {
            fact = gateway.query(new WechatPaymentQuery(
                    requiredEnvironment("YSHOP_MP_APP_ID"),
                    requiredEnvironment("YSHOP_WECHATPAY_MERCHANT_ID"),
                    state.outTradeNo()));
        } catch (RuntimeException ignored) {
            return;
        }
        if ("CLOSED".equals(fact.tradeState())) {
            paymentService.applyPaymentFact(fact);
        }
    }

    private void seedProbeOrder(ProbeState state, String appId, String mchId, String openid) {
        int existing = jdbc.queryForObject(
                "SELECT COUNT(*) FROM yshop_store_order WHERE order_id=?", Integer.class, state.orderId());
        if (existing != 0) throw new IllegalStateException("probe order already exists in the disposable database");
        LocalDateTime created = LocalDateTime.now(ZoneId.of("Asia/Shanghai")).minusMinutes(1);
        LocalDateTime expiresAt = created.plusMinutes(ShopConstants.ORDER_OUTTIME_UNPAY);
        boolean alreadyClosed = "CLOSED".equals(state.stage());
        jdbc.update(
                "INSERT INTO yshop_store_order(id,order_id,uid,paid,status,refund_status,is_system_del,"
                        + "pay_price,pay_type,pay_asset,shop_id,create_time,out_trade_no,deleted) "
                        + "VALUES(?,?,?,0,0,0,0,0.01,'','CASH',1,?,?,?)",
                PROBE_ORDER_ROW_ID, state.orderId(), PROBE_UID, Timestamp.valueOf(created),
                "WV3:" + state.outTradeNo(), alreadyClosed ? 1 : 0);
        jdbc.update(
                "INSERT INTO yshop_order_wechat_v3_payment(order_id,out_trade_no,app_id,mch_id,payer_openid_hash,"
                        + "amount_fen,currency,status,expires_at,next_query_at,query_attempts) "
                        + "VALUES(?,?,?,?,?,1,'CNY',?,?,?,0)",
                state.orderId(), state.outTradeNo(), appId, mchId, openidHash(openid),
                initialPaymentStatus(state.stage()), Timestamp.valueOf(expiresAt),
                Timestamp.valueOf(LocalDateTime.now(ZoneId.of("Asia/Shanghai"))));
    }

    private void createProbeOrderTables() {
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_store_order (id BIGINT NOT NULL PRIMARY KEY,"
                + "order_id VARCHAR(32) NOT NULL UNIQUE,extend_order_id VARCHAR(32) NULL,uid BIGINT NULL,"
                + "real_name VARCHAR(64) NULL,user_phone VARCHAR(32) NULL,user_address VARCHAR(255) NULL,"
                + "cart_id VARCHAR(255) NULL,freight_price DECIMAL(12,2) NULL,total_num INT NULL,"
                + "total_price DECIMAL(12,2) NULL,total_postage DECIMAL(12,2) NULL,pay_price DECIMAL(12,2) NULL,"
                + "pay_postage DECIMAL(12,2) NULL,deduction_price DECIMAL(12,2) NULL,coupon_id INT NULL,"
                + "coupon_price DECIMAL(12,2) NULL,discount_type TINYINT NULL,"
                + "paid INT NULL,pay_time DATETIME(3) NULL,pay_type VARCHAR(32) NULL,"
                + "pay_asset VARCHAR(16) NULL,drink_card_tenths_payable BIGINT NULL,drink_card_shop_id BIGINT NULL,"
                + "order_type VARCHAR(32) NULL,status INT NULL,refund_status INT NULL,refund_reason_wap_img VARCHAR(255) NULL,"
                + "refund_reason_wap_explain VARCHAR(255) NULL,refund_reason_time DATETIME(3) NULL,"
                + "refund_reason_wap VARCHAR(255) NULL,refund_reason VARCHAR(255) NULL,refund_price DECIMAL(12,2) NULL,refunded_fen BIGINT NOT NULL DEFAULT 0,"
                + "delivery_sn VARCHAR(64) NULL,delivery_name VARCHAR(64) NULL,delivery_type VARCHAR(32) NULL,"
                + "delivery_id VARCHAR(64) NULL,delivery_time DATETIME(3) NULL,gain_integral DECIMAL(12,2) NULL,"
                + "use_integral DECIMAL(12,2) NULL,pay_integral DECIMAL(12,2) NULL,back_integral DECIMAL(12,2) NULL,"
                + "mark VARCHAR(255) NULL," + (char) 96 + "unique" + (char) 96 + " VARCHAR(64) NULL,"
                + "remark VARCHAR(255) NULL,mer_id INT NULL,combination_id BIGINT NULL,pink_id BIGINT NULL,"
                + "cost DECIMAL(12,2) NULL,seckill_id BIGINT NULL,bargain_id INT NULL,verify_code VARCHAR(64) NULL,"
                + "store_id INT NULL,shipping_type INT NULL,is_channel INT NULL,is_system_del INT NULL,"
                + "shop_id BIGINT NULL,shop_name VARCHAR(64) NULL,get_time DATETIME(3) NULL,number_id BIGINT NULL,"
                + "out_trade_no VARCHAR(100) NULL,create_time DATETIME(3) NULL,update_time DATETIME(3) NULL,"
                + "creator VARCHAR(64) NULL,updater VARCHAR(64) NULL,deleted TINYINT NOT NULL DEFAULT 0,"
                + "cancel_status TINYINT NOT NULL DEFAULT 0)");
        jdbc.execute("CREATE TABLE IF NOT EXISTS yshop_order_wechat_v3_payment (id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,"
                + "order_id VARCHAR(32) NOT NULL UNIQUE,out_trade_no VARCHAR(32) NOT NULL UNIQUE,"
                + "app_id VARCHAR(64) NOT NULL,mch_id VARCHAR(32) NOT NULL,payer_openid_hash CHAR(64) NULL,"
                + "amount_fen BIGINT NOT NULL,currency VARCHAR(8) NOT NULL,status VARCHAR(32) NOT NULL,"
                + "expires_at DATETIME(3) NOT NULL,transaction_id VARCHAR(64) NULL UNIQUE,jsapi_parameters TEXT NULL,"
                + "success_time DATETIME(3) NULL,next_query_at DATETIME(3) NULL,query_attempts INT NOT NULL DEFAULT 0,"
                + "last_error_code VARCHAR(64) NULL,create_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),"
                + "update_time DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3))");
    }

    private static String initialPaymentStatus(String stage) {
        return switch (stage) {
            case "NEW" -> "PREPAY_REQUESTED";
            case "PREPAY_SENT", "WAIT_FOR_PAY", "CLOSE_REQUESTED", "CLOSE_SENT", "CLOSE_UNKNOWN" -> "WAITING_PAYMENT";
            case "CLOSED" -> "CLOSED";
            default -> "PREPAY_UNKNOWN";
        };
    }

    private static AppPayParam payParam(String orderId) {
        AppPayParam param = new AppPayParam();
        param.setUni(orderId);
        param.setPaytype("weixin");
        param.setFrom("routine");
        param.setConfirmedPayPrice(new java.math.BigDecimal("0.01"));
        return param;
    }

    private void assertDisposableDatasource() {
        try (var connection = dataSource.getConnection()) {
            String jdbcUrl = connection.getMetaData().getURL();
            Matcher matcher = DISPOSABLE_MYSQL_URL.matcher(jdbcUrl);
            if (!matcher.matches()) throw new AssertionError("probe datasource is not disposable MySQL");
            int port = Integer.parseInt(matcher.group(1));
            if (port < 49152 || port > 65535 || port == 48081 || port == 3306) {
                throw new AssertionError("probe datasource port is outside the disposable range");
            }
        } catch (java.sql.SQLException failure) {
            throw new AssertionError("probe datasource is unavailable");
        }
    }

    private static boolean isBlocked(String stage) {
        return stage.startsWith("BLOCKED_");
    }

    private static boolean isBlockedOrUnknown(String stage) {
        return isBlocked(stage) || stage.endsWith("_UNKNOWN");
    }

    private static String requiredEnvironment(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) throw new IllegalStateException("probe input is missing");
        return value;
    }

    private static String openidHash(String openid) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(openid.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    private static final class ProbeState {
        private final String orderId;
        private final String outTradeNo;
        private final int amountFen;
        private final String stage;
        private final String lastRemoteState;
        private final String identitySha256;

        private ProbeState(String orderId, String outTradeNo, int amountFen, String stage,
                           String lastRemoteState, String identitySha256) {
            this.orderId = orderId;
            this.outTradeNo = outTradeNo;
            this.amountFen = amountFen;
            this.stage = stage;
            this.lastRemoteState = lastRemoteState;
            this.identitySha256 = identitySha256;
        }

        String orderId() { return orderId; }
        String outTradeNo() { return outTradeNo; }
        int amountFen() { return amountFen; }
        String stage() { return stage; }
        String lastRemoteState() { return lastRemoteState; }
        String identitySha256() { return identitySha256; }
    }

    private static final class ProbeStateFile {
        private static ProbeState read(Path path) {
            String expectedIdentitySha256 = sha256(requiredEnvironment("YSHOP_MP_APP_ID") + "|"
                    + requiredEnvironment("YSHOP_WECHATPAY_MERCHANT_ID"));
            return read(path, expectedIdentitySha256);
        }

        private static ProbeState read(Path path, String expectedIdentitySha256) {
            try {
                requirePrivateStateFile(path);
                JsonNode json = JSON.readTree(path.toFile());
                if (json == null || json.size() != 9
                        || !json.path("version").isInt() || json.path("version").intValue() != 1
                        || !json.path("amount_fen").isInt() || json.path("amount_fen").intValue() != 1) {
                    throw new IllegalStateException("probe state is invalid");
                }
                String orderId = json.path("order_id").asText();
                String outTradeNo = json.path("out_trade_no").asText();
                String stage = json.path("stage").asText();
                String lastRemoteState = json.path("last_remote_state").asText();
                String identitySha256 = json.path("identity_sha256").asText();
                if (!orderId.matches("P[A-Fa-f0-9]{30}")
                        || !outTradeNo.matches("R[A-Fa-f0-9]{31}")
                        || !identitySha256.matches("[a-f0-9]{64}")
                        || !identitySha256.equals(expectedIdentitySha256)
                        || !Set.of("", "NOTPAY", "SUCCESS", "REFUND", "CLOSED", "REVOKED",
                        "USERPAYING", "PAYERROR", "ACCEPT").contains(lastRemoteState)
                        || !Set.of("NEW", "PREPAY_REQUESTED", "PREPAY_SENT", "PREPAY_UNKNOWN",
                        "QUERY_UNKNOWN", "WAIT_FOR_PAY", "CLOSE_REQUESTED", "CLOSE_SENT",
                        "CLOSE_UNKNOWN", "CLOSED", "BLOCKED_APPID_MCHID_NOT_MATCH",
                        "BLOCKED_FUNDS_STATE", "BLOCKED_NON_NOTPAY").contains(stage)
                        || !sha256(orderId).equals(json.path("order_id_sha256").asText())
                        || !sha256(outTradeNo).equals(json.path("out_trade_no_sha256").asText())) {
                    throw new IllegalStateException("probe state is invalid");
                }
                return new ProbeState(orderId, outTradeNo, 1, stage, lastRemoteState, identitySha256);
            } catch (IOException failure) {
                throw new IllegalStateException("probe state is unavailable");
            }
        }

        private static void writeTransition(Path path, String stage, String remoteState) {
            String expectedIdentitySha256 = sha256(requiredEnvironment("YSHOP_MP_APP_ID") + "|"
                    + requiredEnvironment("YSHOP_WECHATPAY_MERCHANT_ID"));
            writeTransition(path, stage, remoteState, expectedIdentitySha256);
        }

        private static void writeTransition(
                Path path, String stage, String remoteState, String expectedIdentitySha256) {
            try {
                requirePrivateStateFile(path);
                read(path, expectedIdentitySha256);
                JsonNode parsed = JSON.readTree(path.toFile());
                if (!(parsed instanceof ObjectNode state)) throw new IllegalStateException("probe state is invalid");
                if (!stage.matches("[A-Z_]{2,40}")) throw new IllegalStateException("probe state transition is invalid");
                if (remoteState != null && !Set.of("NOTPAY", "SUCCESS", "REFUND", "CLOSED",
                        "REVOKED", "USERPAYING", "PAYERROR", "ACCEPT").contains(remoteState)) {
                    throw new IllegalStateException("probe remote state is invalid");
                }
                state.put("stage", stage);
                if (remoteState != null) state.put("last_remote_state", remoteState);
                Path temporary = path.resolveSibling(path.getFileName() + ".java-tmp");
                Files.deleteIfExists(temporary);
                Files.createFile(temporary, PosixFilePermissions.asFileAttribute(
                        EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)));
                JSON.writeValue(temporary.toFile(), state);
                try {
                    Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException unsupported) {
                    Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
                }
                Files.setPosixFilePermissions(path, EnumSet.of(
                        PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
                requirePrivateStateFile(path);
                appendAudit(path, state, stage, remoteState);
            } catch (IOException failure) {
                throw new IllegalStateException("probe state could not be updated");
            }
        }

        private static Path auditPath(Path statePath) {
            return statePath.resolveSibling(statePath.getFileName() + ".audit.jsonl");
        }

        private static void appendAudit(Path statePath, ObjectNode state, String stage,
                                        String remoteState) throws IOException {
            Path audit = auditPath(statePath);
            if (!Files.exists(audit, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
                Files.createFile(audit, PosixFilePermissions.asFileAttribute(
                        EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)));
            }
            requirePrivateStateFile(audit);
            if (!Files.getOwner(audit, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    .equals(Files.getOwner(statePath, java.nio.file.LinkOption.NOFOLLOW_LINKS))) {
                throw new IllegalStateException("probe evidence owner is invalid");
            }
            ObjectNode event = JSON.createObjectNode();
            event.put("version", 1);
            event.put("observed_utc", java.time.Instant.now().toString());
            event.put("stage", stage);
            if (remoteState == null) event.putNull("remote_state");
            else event.put("remote_state", remoteState);
            event.put("frozen_amount_fen", 1);
            event.put("currency", "CNY");
            event.put("order_id_sha256", state.path("order_id_sha256").asText());
            event.put("out_trade_no_sha256", state.path("out_trade_no_sha256").asText());
            event.put("source", "SDK_GATEWAY_RECORDER");
            Files.writeString(audit, JSON.writeValueAsString(event) + "\n", StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.WRITE, java.nio.file.StandardOpenOption.APPEND,
                    java.nio.file.LinkOption.NOFOLLOW_LINKS);
        }

        private static void writeInitial(
                Path path, String orderId, String outTradeNo, String identitySha256) throws IOException {
            ObjectNode state = JSON.createObjectNode();
            state.put("version", 1);
            state.put("order_id", orderId);
            state.put("out_trade_no", outTradeNo);
            state.put("amount_fen", 1);
            state.put("stage", "NEW");
            state.put("last_remote_state", "");
            state.put("identity_sha256", identitySha256);
            state.put("order_id_sha256", sha256(orderId));
            state.put("out_trade_no_sha256", sha256(outTradeNo));
            Files.createFile(path, PosixFilePermissions.asFileAttribute(
                    EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)));
            JSON.writeValue(path.toFile(), state);
            requirePrivateStateFile(path);
        }

        private static void requirePrivateStateFile(Path path) throws IOException {
            if (!Files.isRegularFile(path, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                    || Files.isSymbolicLink(path)) {
                throw new IllegalStateException("probe state file is invalid");
            }
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(path);
            if (permissions.stream().anyMatch(permission -> permission.name().startsWith("GROUP_")
                    || permission.name().startsWith("OTHERS_"))) {
                throw new IllegalStateException("probe state file is not private");
            }
        }

        private static String sha256(String input) {
            return openidHash(input);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ProbeConfiguration {
        @Bean
        @Primary
        WechatV3Gateway probeGateway() {
            if (!"1".equals(System.getenv("WECHAT_V3_PROBE_RUN"))) {
                return new DisabledGateway();
            }
            co.yixiang.yshop.module.pay.v3.WechatV3Properties properties =
                    new co.yixiang.yshop.module.pay.v3.WechatV3Properties();
            properties.setEnabled(true);
            properties.setAppId(requiredEnvironment("YSHOP_MP_APP_ID"));
            properties.setMerchantId(requiredEnvironment("YSHOP_WECHATPAY_MERCHANT_ID"));
            properties.setMerchantSerialNumber(requiredEnvironment("YSHOP_WECHATPAY_MERCHANT_SERIAL"));
            properties.setPrivateKeyPem(requiredEnvironment("YSHOP_WECHATPAY_PRIVATE_KEY_PEM"));
            properties.setApiV3Key(requiredEnvironment("YSHOP_WECHATPAY_API_V3_KEY"));
            properties.setPublicKeyId(requiredEnvironment("YSHOP_WECHATPAY_PUBLIC_KEY_ID"));
            properties.setPublicKeyPem(requiredEnvironment("YSHOP_WECHATPAY_PUBLIC_KEY_PEM"));
            properties.setNotifyBaseUrl("https://shangshui.online");
            return recordingGateway(new co.yixiang.yshop.module.pay.v3.WechatV3GatewayImpl(properties));
        }
    }

    private static WechatV3Gateway recordingGateway(WechatV3Gateway delegate) {
        return recordingGateway(delegate, null, null);
    }

    private static WechatV3Gateway recordingGateway(
            WechatV3Gateway delegate, Path fixedStatePath, String fixedIdentitySha256) {
        Path statePath = fixedStatePath == null ? probeStatePath() : fixedStatePath;
        String expectedIdentitySha256 = fixedIdentitySha256 == null
                ? ProbeStateFile.sha256(requiredEnvironment("YSHOP_MP_APP_ID") + "|"
                        + requiredEnvironment("YSHOP_WECHATPAY_MERCHANT_ID"))
                : fixedIdentitySha256;
        return (WechatV3Gateway) Proxy.newProxyInstance(
                WechatV3Gateway.class.getClassLoader(),
                new Class<?>[]{WechatV3Gateway.class},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return switch (method.getName()) {
                            case "toString" -> "WechatV3ProbeGateway";
                            case "hashCode" -> System.identityHashCode(proxy);
                            case "equals" -> proxy == args[0];
                            default -> null;
                        };
                    }
                    if ("prepay".equals(method.getName())) {
                        WechatJsapiPayRequest request = (WechatJsapiPayRequest) args[0];
                        requireProbeIdentity(request.outTradeNo(), request.amountFen(), statePath,
                                expectedIdentitySha256);
                        ProbeStateFile.writeTransition(
                                statePath, "PREPAY_REQUESTED", null, expectedIdentitySha256);
                    } else if ("query".equals(method.getName())) {
                        requireProbeIdentity(((WechatPaymentQuery) args[0]).outTradeNo(), null,
                                statePath, expectedIdentitySha256);
                    } else if ("close".equals(method.getName())) {
                        requireProbeIdentity(((WechatPaymentQuery) args[0]).outTradeNo(), null,
                                statePath, expectedIdentitySha256);
                        ProbeStateFile.writeTransition(
                                statePath, "CLOSE_REQUESTED", null, expectedIdentitySha256);
                    }
                    Object result;
                    try {
                        result = method.invoke(delegate, args);
                    } catch (InvocationTargetException wrapped) {
                        Throwable failure = wrapped.getCause();
                        if ("prepay".equals(method.getName())) {
                            if (failure instanceof co.yixiang.yshop.module.pay.v3.WechatV3GatewayException gatewayFailure
                                    && gatewayFailure.isAppIdMerchantMismatch()) {
                                ProbeStateFile.writeTransition(
                                        statePath, "BLOCKED_APPID_MCHID_NOT_MATCH", null,
                                        expectedIdentitySha256);
                            } else {
                                ProbeStateFile.writeTransition(
                                        statePath, "PREPAY_UNKNOWN", null, expectedIdentitySha256);
                            }
                        } else if ("query".equals(method.getName())) {
                            ProbeStateFile.writeTransition(
                                    statePath, "QUERY_UNKNOWN", null, expectedIdentitySha256);
                        } else if ("close".equals(method.getName())) {
                            ProbeStateFile.writeTransition(
                                    statePath, "CLOSE_UNKNOWN", null, expectedIdentitySha256);
                        }
                        throw failure;
                    }
                    if ("prepay".equals(method.getName())) {
                        ProbeStateFile.writeTransition(
                                statePath, "PREPAY_SENT", null, expectedIdentitySha256);
                    } else if ("query".equals(method.getName())) {
                        WechatPaymentFact fact = (WechatPaymentFact) result;
                        String tradeState = fact == null ? null : fact.tradeState();
                        String stage = "NOTPAY".equals(tradeState) ? "WAIT_FOR_PAY"
                                : "CLOSED".equals(tradeState) ? "CLOSED"
                                : ("SUCCESS".equals(tradeState) || "REFUND".equals(tradeState)) ? "BLOCKED_FUNDS_STATE"
                                : "BLOCKED_NON_NOTPAY";
                        String safeRemoteState = tradeState != null && Set.of("NOTPAY", "SUCCESS", "REFUND", "CLOSED",
                                "REVOKED", "USERPAYING", "PAYERROR", "ACCEPT").contains(tradeState)
                                ? tradeState : null;
                        ProbeStateFile.writeTransition(
                                statePath, stage, safeRemoteState, expectedIdentitySha256);
                        if (!"NOTPAY".equals(tradeState) && !"CLOSED".equals(tradeState)) {
                            throw new IllegalStateException("probe blocked by unexpected payment state");
                        }
                    } else if ("close".equals(method.getName())) {
                        ProbeStateFile.writeTransition(
                                statePath, "CLOSE_SENT", null, expectedIdentitySha256);
                    }
                    return result;
                });
    }

    private static void requireProbeIdentity(
            String outTradeNo, Long amountFen, Path statePath, String expectedIdentitySha256) {
        ProbeState state = ProbeStateFile.read(statePath, expectedIdentitySha256);
        if (!state.outTradeNo().equals(outTradeNo)
                || (amountFen != null && amountFen != 1L)) {
            throw new IllegalStateException("probe transaction identity changed");
        }
    }

    private static Path probeStatePath() {
        return Path.of(requiredEnvironment("WECHAT_V3_PROBE_STATE_FILE"));
    }

    private static final class DisabledGateway implements WechatV3Gateway {
        private IllegalStateException disabled() {
            return new IllegalStateException("live probe is not armed");
        }
        public boolean isEnabled() { return false; }
        public co.yixiang.yshop.module.pay.v3.api.WechatMerchantIdentity merchantIdentity() { throw disabled(); }
        public co.yixiang.yshop.module.pay.v3.api.WechatJsapiPayParameters prepay(WechatJsapiPayRequest request) { throw disabled(); }
        public WechatPaymentFact query(WechatPaymentQuery request) { throw disabled(); }
        public void close(WechatPaymentQuery request) { throw disabled(); }
        public co.yixiang.yshop.module.pay.v3.api.WechatRefundFact refund(
                co.yixiang.yshop.module.pay.v3.api.WechatRefundRequest request) { throw disabled(); }
        public co.yixiang.yshop.module.pay.v3.api.WechatRefundFact queryRefund(
                co.yixiang.yshop.module.pay.v3.api.WechatRefundQuery request) { throw disabled(); }
        public WechatPaymentFact parsePaymentNotification(
                co.yixiang.yshop.module.pay.v3.api.WechatV3NotificationRequest request) { throw disabled(); }
        public co.yixiang.yshop.module.pay.v3.api.WechatRefundFact parseRefundNotification(
                co.yixiang.yshop.module.pay.v3.api.WechatV3NotificationRequest request) { throw disabled(); }
    }

    private static final class FakeGateway implements WechatV3Gateway {
        private final List<String> calls = new ArrayList<>();
        private final List<String> outTradeNumbers = new ArrayList<>();
        private int prepayFailuresRemaining;
        private int queryCalls;
        private int refundCalls;
        private String fixedQueryState;

        private FakeGateway() { }

        private FakeGateway(int prepayFailuresRemaining) {
            this.prepayFailuresRemaining = prepayFailuresRemaining;
        }

        private FakeGateway(String queryState) {
            this.fixedQueryState = queryState;
        }

        @Override public boolean isEnabled() { return true; }

        @Override public WechatMerchantIdentity merchantIdentity() {
            return new WechatMerchantIdentity(FORMAL_APP_ID, OFFLINE_MCH_ID);
        }

        @Override public WechatJsapiPayParameters prepay(WechatJsapiPayRequest request) {
            assertEquals(FORMAL_APP_ID, request.appId());
            assertEquals(OFFLINE_MCH_ID, request.mchId());
            assertEquals(1L, request.amountFen());
            assertEquals("CNY", request.currency());
            assertEquals(OFFLINE_OPENID, request.openid());
            outTradeNumbers.add(request.outTradeNo());
            if (prepayFailuresRemaining > 0) {
                prepayFailuresRemaining--;
                calls.add("prepay:UNKNOWN");
                throw new IllegalStateException();
            }
            calls.add("prepay");
            return new WechatJsapiPayParameters(
                    request.appId(), "1", "offline-nonce", "prepay_id=offline-probe", "RSA", "offline-signature");
        }

        @Override public WechatPaymentFact query(WechatPaymentQuery request) {
            String state = fixedQueryState != null ? fixedQueryState
                    : queryCalls++ == 0 ? "NOTPAY" : "CLOSED";
            calls.add("query:" + state);
            outTradeNumbers.add(request.outTradeNo());
            return new WechatPaymentFact(
                    request.outTradeNo(), "offline-transaction", request.appId(), request.mchId(),
                    1L, "CNY", state, java.time.OffsetDateTime.now());
        }

        @Override public void close(WechatPaymentQuery request) {
            calls.add("close");
            outTradeNumbers.add(request.outTradeNo());
        }

        @Override public co.yixiang.yshop.module.pay.v3.api.WechatRefundFact refund(
                co.yixiang.yshop.module.pay.v3.api.WechatRefundRequest request) {
            refundCalls++;
            throw new AssertionError("offline unpaid flow must not issue a refund");
        }

        @Override public co.yixiang.yshop.module.pay.v3.api.WechatRefundFact queryRefund(
                co.yixiang.yshop.module.pay.v3.api.WechatRefundQuery request) {
            throw new AssertionError("offline unpaid flow must not query a refund");
        }

        @Override public WechatPaymentFact parsePaymentNotification(
                co.yixiang.yshop.module.pay.v3.api.WechatV3NotificationRequest request) {
            throw new AssertionError("offline unpaid flow must not parse a notification");
        }

        @Override public co.yixiang.yshop.module.pay.v3.api.WechatRefundFact parseRefundNotification(
                co.yixiang.yshop.module.pay.v3.api.WechatV3NotificationRequest request) {
            throw new AssertionError("offline unpaid flow must not parse a notification");
        }
    }
}
