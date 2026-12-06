package co.yixiang.yshop.module.member.service.auth;

import cn.binarywang.wx.miniapp.api.WxMaService;
import cn.binarywang.wx.miniapp.api.WxMaUserService;
import cn.binarywang.wx.miniapp.bean.Watermark;
import cn.binarywang.wx.miniapp.bean.WxMaPhoneNumberInfo;
import co.yixiang.yshop.framework.common.enums.CommonStatusEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.datasource.config.YshopDataSourceAutoConfiguration;
import co.yixiang.yshop.framework.mybatis.config.YshopMybatisAutoConfiguration;
import co.yixiang.yshop.framework.mybatis.core.util.MyBatisUtils;
import co.yixiang.yshop.framework.tenant.config.TenantProperties;
import co.yixiang.yshop.framework.tenant.core.context.TenantContextHolder;
import co.yixiang.yshop.framework.tenant.core.db.TenantDatabaseInterceptor;
import co.yixiang.yshop.module.coupon.service.couponuser.AppCouponUserService;
import co.yixiang.yshop.module.infra.api.file.FileApi;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.dal.mysql.user.MemberUserMapper;
import co.yixiang.yshop.module.member.dal.redis.order.MiniRedisDAO;
import co.yixiang.yshop.module.member.dal.mysql.userbill.UserBillMapper;
import co.yixiang.yshop.module.member.service.user.MemberUserServiceImpl;
import co.yixiang.yshop.module.member.enums.ErrorCodeConstants;
import co.yixiang.yshop.module.member.service.userbill.UserBillService;
import co.yixiang.yshop.module.system.api.logger.LoginLogApi;
import co.yixiang.yshop.module.system.api.oauth2.OAuth2TokenApi;
import co.yixiang.yshop.module.system.api.oauth2.dto.OAuth2AccessTokenCreateReqDTO;
import co.yixiang.yshop.module.system.api.oauth2.dto.OAuth2AccessTokenRespDTO;
import co.yixiang.yshop.module.system.api.sms.SmsCodeApi;
import co.yixiang.yshop.module.system.api.social.SocialUserApi;
import com.alibaba.druid.spring.boot4.autoconfigure.DruidDataSourceAutoConfigure;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.autoconfigure.MybatisPlusAutoConfiguration;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import jakarta.annotation.Resource;
import me.chanjar.weixin.mp.api.WxMpService;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.parallel.Execution;
import org.junit.jupiter.api.parallel.ExecutionMode;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceAutoConfiguration;
import org.springframework.boot.jdbc.autoconfigure.DataSourceTransactionManagerAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Opt-in integration coverage for MySQL locking, constraints and tenant SQL rewriting.
 * It accepts only a verified synthetic server on 127.0.0.1:49406.
 */
@EnabledIfSystemProperty(named = "legacy.member.audit.enabled", matches = "true")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.NONE,
        classes = LegacyMemberClaimMySqlIntegrationTest.TestApplication.class,
        properties = {
                "spring.config.name=river-member-claim-mysql-isolated-test",
                "spring.config.location=optional:classpath:/META-INF/river-member-claim-empty-config/",
                "spring.datasource.type=com.alibaba.druid.pool.DruidDataSource",
                "spring.sql.init.mode=never",
                "yshop.info.base-package=co.yixiang.yshop.module.member",
                "mybatis-plus.global-config.db-config.id-type=ASSIGN_ID",
                "mybatis-plus.global-config.db-config.logic-delete-field=deleted",
                "mybatis-plus.global-config.db-config.logic-not-delete-value=0",
                "mybatis-plus.global-config.db-config.logic-delete-value=1"
        })
@Execution(ExecutionMode.SAME_THREAD)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LegacyMemberClaimMySqlIntegrationTest {

    private static final String REQUIRED_URL = "jdbc:mysql://127.0.0.1:49406/";
    private static final String SCHEMA_PREFIX = "river_member_claim_";
    private static final long TENANT_A = 710001L;
    private static final long TENANT_B = 710002L;

    private static String schemaName;
    private static boolean schemaCreated;
    private static Connection bootstrapConnection;
    private static Path expectedDataDirectory;
    private static String expectedServerUuid;
    private static Thread schemaCleanupShutdownHook;

    @Resource
    private MemberAuthServiceImpl authService;
    @Resource
    private MemberUserMapper memberUserMapper;
    @Resource
    private DataSource dataSource;

    @MockitoBean private SmsCodeApi smsCodeApi;
    @MockitoBean private LoginLogApi loginLogApi;
    @MockitoBean private OAuth2TokenApi oauth2TokenApi;
    @MockitoBean private SocialUserApi socialUserApi;
    @MockitoBean private WxMaService wxMaService;
    @MockitoBean private WxMaUserService wxMaUserService;
    @MockitoBean private WxMpService wxMpService;
    @MockitoBean private PasswordEncoder passwordEncoder;
    @MockitoBean private MiniRedisDAO miniRedisDAO;
    @MockitoBean private WechatMiniProgramLoginConfig miniProgramLoginConfig;
    @MockitoBean private FileApi fileApi;
    @MockitoBean private AppCouponUserService appCouponUserService;
    @MockitoBean private UserBillMapper userBillMapper;
    @MockitoBean private UserBillService userBillService;

    private JdbcTemplate jdbcTemplate;

    @DynamicPropertySource
    static void configureOnlyVerifiedSyntheticDatabase(DynamicPropertyRegistry registry) {
        String schema = prepareIsolatedSchema();
        registry.add("spring.datasource.url", () -> schemaJdbcUrl(schema));
        registry.add("spring.datasource.username", () -> "root");
        registry.add("spring.datasource.password", () -> "");
        registry.add("spring.datasource.driver-class-name", () -> "com.mysql.cj.jdbc.Driver");
    }

    @BeforeEach
    void createSyntheticSchemaAndSetTenantContext() {
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS yshop_user (
                    id BIGINT NOT NULL PRIMARY KEY,
                    username VARCHAR(255), password VARCHAR(255), real_name VARCHAR(25),
                    birthday VARCHAR(100), card_id VARCHAR(20), mark VARCHAR(255),
                    partner_id INT, group_id INT, nickname VARCHAR(100), avatar VARCHAR(256),
                    mobile VARCHAR(15), login_date DATETIME(6), login_ip VARCHAR(255),
                    register_ip VARCHAR(255), add_ip VARCHAR(100), creator VARCHAR(64),
                    create_time DATETIME(6), updater VARCHAR(64), update_time DATETIME(6),
                    last_ip VARCHAR(100), now_money DECIMAL(12,2), brokerage_price DECIMAL(12,2),
                    integral DECIMAL(12,2), sign_num INT, status TINYINT, level TINYINT,
                    spread_uid BIGINT, spread_time DATETIME(6), user_type VARCHAR(32),
                    is_promoter TINYINT, pay_count INT, spread_count INT, addres VARCHAR(255),
                    adminid INT, login_type VARCHAR(36), openid VARCHAR(100),
                    routine_openid VARCHAR(100), legacy_source VARCHAR(32),
                    legacy_member_id VARCHAR(128), legacy_import_batch VARCHAR(128),
                    gender TINYINT, wx_profile JSON,
                    tenant_id BIGINT NOT NULL, deleted TINYINT(1) NOT NULL DEFAULT 0,
                    UNIQUE KEY uk_yshop_user_mobile (mobile),
                    UNIQUE KEY uk_yshop_user_routine_openid (routine_openid)
                ) ENGINE=InnoDB
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS yshop_member_legacy_claim (
                    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
                    tenant_id BIGINT NOT NULL,
                    member_user_id BIGINT NOT NULL,
                    legacy_source VARCHAR(32) NOT NULL,
                    legacy_member_id VARCHAR(128) NOT NULL,
                    legacy_import_batch VARCHAR(128) NOT NULL,
                    claim_channel VARCHAR(32) NOT NULL,
                    claimed_at DATETIME(6) NOT NULL,
                    UNIQUE KEY uk_legacy_claim_member (member_user_id),
                    UNIQUE KEY uk_legacy_claim_tenant_identity
                        (tenant_id, legacy_source, legacy_member_id)
                ) ENGINE=InnoDB
                """);
        jdbcTemplate.update("DELETE FROM yshop_member_legacy_claim");
        jdbcTemplate.update("DELETE FROM yshop_user");

        TenantContextHolder.clear();
        TenantContextHolder.setTenantId(TENANT_A);
        setSyntheticRequestContext();
        when(passwordEncoder.encode(anyString())).thenReturn("synthetic-password-hash");
        stubRedisForSyntheticAttempts();
    }

    @AfterEach
    void clearThreadContexts() {
        try {
            TenantContextHolder.clear();
        } finally {
            RequestContextHolder.resetRequestAttributes();
        }
    }

    @AfterAll
    void dropOnlyThisRunSchemaAndCloseBootstrapConnection() {
        Throwable failure = null;
        try {
            dropGeneratedSchemaIfOwned();
        } catch (Throwable cleanupFailure) {
            failure = cleanupFailure;
        } finally {
            if (!schemaCreated) removeSchemaCleanupShutdownHook();
            closeBootstrapConnection(failure);
        }
        if (failure != null) {
            throw new IllegalStateException("Synthetic MySQL schema cleanup failed", failure);
        }
    }

    @Test
    void verifiedLegacyClaimIsIdempotentAndPreservesUidAssetsAndImportProvenance() {
        String mobile = "00000000001";
        String openid = "synthetic-openid-claim-001";
        MemberUserDO legacy = legacyUser(710101L, mobile, "legacy-member-001", TENANT_A);
        legacy.setOpenid("synthetic-official-openid-001");
        legacy.setNowMoney(new BigDecimal("124.50"));
        legacy.setIntegral(new BigDecimal("37.00"));
        memberUserMapper.insert(legacy);
        stubPhoneAuthorization(mobile, openid, "synthetic-encrypted-001", "synthetic-iv-001");
        stubTokenIssuanceRequiringTransaction();

        var first = authService.weixinMiniAppLogin3(
                "synthetic-encrypted-001", "synthetic-iv-001", openid, null);
        assertEquals(legacy.getId(), first.getUserId());

        assertEquals(1, memberUserMapper.update(null, new LambdaUpdateWrapper<MemberUserDO>()
                .set(MemberUserDO::getLegacyImportBatch, "synthetic-batch-002")
                .eq(MemberUserDO::getId, legacy.getId())));
        var retry = authService.weixinMiniAppLogin3(
                "synthetic-encrypted-001", "synthetic-iv-001", openid, null);

        MemberUserDO after = memberUserMapper.selectById(legacy.getId());
        assertEquals(legacy.getId(), retry.getUserId());
        assertEquals(Long.valueOf(TENANT_A), after.getTenantId());
        assertEquals(openid, after.getRoutineOpenid());
        assertEquals("synthetic-official-openid-001", after.getOpenid());
        assertEquals(new BigDecimal("124.50"), after.getNowMoney());
        assertEquals(new BigDecimal("37.00"), after.getIntegral());
        assertNull(after.getLegacySource());
        assertNull(after.getLegacyMemberId());
        assertNull(after.getLegacyImportBatch());
        LegacyMetadata storedMetadata = readLegacyMetadata(legacy.getId());
        assertEquals("legacy_h5", storedMetadata.source());
        assertEquals("legacy-member-001", storedMetadata.memberId());
        assertEquals("synthetic-batch-002", storedMetadata.importBatch());
        assertEquals(1, claimCount(TENANT_A));
        assertEquals("synthetic-batch-001", jdbcTemplate.queryForObject(
                "SELECT legacy_import_batch FROM yshop_member_legacy_claim"
                        + " WHERE tenant_id = ? AND member_user_id = ?",
                String.class, TENANT_A, legacy.getId()));
    }

    @Test
    void existingDifferentRoutineOpenIdIsRejectedWithoutChangingTheMember() {
        String mobile = "00000000002";
        String previousOpenid = "synthetic-openid-existing-001";
        MemberUserDO legacy = legacyUser(710102L, mobile, "legacy-member-occupied-001", TENANT_A);
        legacy.setRoutineOpenid(previousOpenid);
        legacy.setNowMoney(new BigDecimal("45.25"));
        legacy.setIntegral(new BigDecimal("8.00"));
        memberUserMapper.insert(legacy);
        stubPhoneAuthorization(mobile, "synthetic-openid-request-001",
                "synthetic-encrypted-occupied-001", "synthetic-iv-occupied-001");

        assertThrows(RuntimeException.class, () -> authService.weixinMiniAppLogin3(
                "synthetic-encrypted-occupied-001", "synthetic-iv-occupied-001",
                "synthetic-openid-request-001", null));

        MemberUserDO after = memberUserMapper.selectById(legacy.getId());
        assertEquals(previousOpenid, after.getRoutineOpenid());
        assertEquals(new BigDecimal("45.25"), after.getNowMoney());
        assertEquals(new BigDecimal("8.00"), after.getIntegral());
        assertEquals(0, claimCount(TENANT_A));
        verify(oauth2TokenApi, never()).createAccessToken(any());
    }

    @Test
    void disabledLegacyMemberCannotBeClaimedOrReceiveToken() {
        String mobile = "00000000003";
        MemberUserDO legacy = legacyUser(710103L, mobile, "legacy-member-disabled-001", TENANT_A);
        legacy.setStatus(CommonStatusEnum.DISABLE.getStatus());
        memberUserMapper.insert(legacy);
        stubPhoneAuthorization(mobile, "synthetic-openid-disabled-001",
                "synthetic-encrypted-disabled-001", "synthetic-iv-disabled-001");

        assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin3(
                "synthetic-encrypted-disabled-001", "synthetic-iv-disabled-001",
                "synthetic-openid-disabled-001", null));

        assertEquals(CommonStatusEnum.DISABLE.getStatus(),
                memberUserMapper.selectById(legacy.getId()).getStatus());
        assertNull(memberUserMapper.selectById(legacy.getId()).getRoutineOpenid());
        assertEquals(0, claimCount(TENANT_A));
        verify(oauth2TokenApi, never()).createAccessToken(any());
    }

    @Test
    void newVerifiedPhoneCreatesMemberThroughRealUserServiceAndMyBatis() {
        String mobile = "00000000004";
        String openid = "synthetic-openid-new-001";
        stubPhoneAuthorization(mobile, openid, "synthetic-encrypted-new-001", "synthetic-iv-new-001");
        stubTokenIssuanceRequiringTransaction();

        var result = authService.weixinMiniAppLogin3(
                "synthetic-encrypted-new-001", "synthetic-iv-new-001", openid, null);

        MemberUserDO created = memberUserMapper.selectByMobile(mobile);
        assertNotNull(created);
        assertEquals(created.getId(), result.getUserId());
        assertEquals(Long.valueOf(TENANT_A), created.getTenantId());
        assertEquals(openid, created.getRoutineOpenid());
        assertNull(created.getLegacySource());
        assertNull(created.getLegacyMemberId());
        assertNull(created.getLegacyImportBatch());
        LegacyMetadata storedMetadata = readLegacyMetadata(created.getId());
        assertNull(storedMetadata.source());
        assertNull(storedMetadata.memberId());
        assertNull(storedMetadata.importBatch());
        assertEquals(0, claimCount(TENANT_A));
    }

    @Test
    void actualMySqlConstraintsEnforceGlobalPhoneOpenIdAndTenantScopedLegacyIdentity() {
        insertBareUser(710201L, TENANT_A, "00000000005", null);
        insertBareUser(710202L, TENANT_A, "00000000006", "synthetic-openid-unique-001");

        assertThrows(DuplicateKeyException.class,
                () -> insertBareUser(710203L, TENANT_A, "00000000005", null));
        assertThrows(DuplicateKeyException.class,
                () -> insertBareUser(710204L, TENANT_A, "00000000007", "synthetic-openid-unique-001"));

        insertBareClaim(710201L, TENANT_A, "legacy_h5", "legacy-unique-001", "synthetic-batch-001");
        assertThrows(DuplicateKeyException.class,
                () -> insertBareClaim(710202L, TENANT_A, "legacy_h5",
                        "legacy-unique-001", "synthetic-batch-002"));
        insertBareClaim(710203L, TENANT_B, "legacy_h5", "legacy-unique-001", "synthetic-batch-003");
        assertThrows(DuplicateKeyException.class,
                () -> insertBareClaim(710201L, TENANT_B, "legacy_h5",
                        "legacy-unique-other-tenant", "synthetic-batch-004"));
    }

    @Test
    void tenantBCannotSeeOrClaimTenantAMemberWithTheSameGloballyUniquePhone() {
        String mobile = "00000000008";
        MemberUserDO tenantA = legacyUser(710301L, mobile, "legacy-member-cross-tenant-001", TENANT_A);
        tenantA.setNowMoney(new BigDecimal("19.75"));
        tenantA.setIntegral(new BigDecimal("4.00"));
        memberUserMapper.insert(tenantA);

        TenantContextHolder.setTenantId(TENANT_B);
        assertNull(memberUserMapper.selectByMobile(mobile),
                "the production tenant interceptor must hide tenant A's user row");
        stubPhoneAuthorization(mobile, "synthetic-openid-cross-tenant-001",
                "synthetic-encrypted-cross-tenant-001", "synthetic-iv-cross-tenant-001");

        assertThrows(RuntimeException.class, () -> authService.weixinMiniAppLogin3(
                "synthetic-encrypted-cross-tenant-001", "synthetic-iv-cross-tenant-001",
                "synthetic-openid-cross-tenant-001", null));

        assertNull(memberUserMapper.selectByMobile(mobile),
                "the failed tenant B insert must not expose tenant A's row");
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM yshop_user WHERE mobile = ?", Integer.class, mobile));
        assertEquals(0, claimCount(TENANT_B));

        TenantContextHolder.setTenantId(TENANT_A);
        MemberUserDO after = memberUserMapper.selectById(tenantA.getId());
        assertEquals(Long.valueOf(TENANT_A), after.getTenantId());
        assertNull(after.getRoutineOpenid());
        assertEquals(new BigDecimal("19.75"), after.getNowMoney());
        assertEquals(new BigDecimal("4.00"), after.getIntegral());
        assertEquals(tenantA.getId(), memberUserMapper.selectByMobile(mobile).getId());
        assertEquals(0, claimCount(TENANT_A));
        verify(oauth2TokenApi, never()).createAccessToken(any());
    }

    @Test
    void claimAuditConstraintFailureRollsBackBindingBeforeTokenIssuance() {
        String mobile = "00000000009";
        String openid = "synthetic-openid-audit-failure-001";
        MemberUserDO legacy = legacyUser(710401L, mobile, "legacy-member-audit-failure-001", TENANT_A);
        memberUserMapper.insert(legacy);
        stubPhoneAuthorization(mobile, openid, "synthetic-encrypted-audit-failure-001",
                "synthetic-iv-audit-failure-001");
        jdbcTemplate.execute("""
                ALTER TABLE yshop_member_legacy_claim
                ADD CONSTRAINT reject_synthetic_legacy_claim
                CHECK (legacy_source <> 'legacy_h5')
                """);
        try {
            assertThrows(RuntimeException.class, () -> authService.weixinMiniAppLogin3(
                    "synthetic-encrypted-audit-failure-001", "synthetic-iv-audit-failure-001", openid, null));

            assertNull(memberUserMapper.selectById(legacy.getId()).getRoutineOpenid());
            assertEquals(0, claimCount(TENANT_A));
            verify(oauth2TokenApi, never()).createAccessToken(any());
            verify(miniRedisDAO).releaseVerifiedOpenIdAttempt(eq(WechatMiniProgramLoginConfig.FORMAL_APP_ID),
                    eq(legacy.getId()), eq(openid), anyString());
        } finally {
            jdbcTemplate.execute("ALTER TABLE yshop_member_legacy_claim"
                    + " DROP CHECK reject_synthetic_legacy_claim");
        }
    }

    @Test
    void tokenFailureRollsBackTheClaimAndBinding() {
        String mobile = "00000000010";
        String openid = "synthetic-openid-token-failure-001";
        MemberUserDO legacy = legacyUser(710402L, mobile, "legacy-member-token-failure-001", TENANT_A);
        memberUserMapper.insert(legacy);
        stubPhoneAuthorization(mobile, openid, "synthetic-encrypted-token-failure-001",
                "synthetic-iv-token-failure-001");
        when(oauth2TokenApi.createAccessToken(any(OAuth2AccessTokenCreateReqDTO.class)))
                .thenThrow(new IllegalStateException("synthetic token issuance failure"));

        assertThrows(RuntimeException.class, () -> authService.weixinMiniAppLogin3(
                "synthetic-encrypted-token-failure-001", "synthetic-iv-token-failure-001", openid, null));

        assertNull(memberUserMapper.selectById(legacy.getId()).getRoutineOpenid());
        assertEquals(0, claimCount(TENANT_A));
        verify(miniRedisDAO, never()).deleteVerifiedSessionKey(
                WechatMiniProgramLoginConfig.FORMAL_APP_ID, openid);
        verify(oauth2TokenApi, never()).removeAccessToken(anyString());
    }

    @Test
    void mysqlRowLockAllowsOnlyOneDifferentOpenIdForTheSamePhone() throws Exception {
        String mobile = "00000000011";
        MemberUserDO legacy = legacyUser(710501L, mobile, "legacy-member-race-same-phone-001", TENANT_A);
        memberUserMapper.insert(legacy);
        stubPhoneAuthorization(mobile, "synthetic-openid-race-phone-a",
                "synthetic-encrypted-race-phone-a", "synthetic-iv-race-phone-a");
        stubPhoneAuthorization(mobile, "synthetic-openid-race-phone-b",
                "synthetic-encrypted-race-phone-b", "synthetic-iv-race-phone-b");
        stubTokenIssuanceRequiringTransaction();

        int successes = runTwoPhoneLogins(
                new LoginInput("synthetic-encrypted-race-phone-a", "synthetic-iv-race-phone-a",
                        "synthetic-openid-race-phone-a"),
                new LoginInput("synthetic-encrypted-race-phone-b", "synthetic-iv-race-phone-b",
                        "synthetic-openid-race-phone-b"));

        assertEquals(1, successes);
        assertTrue(Set.of("synthetic-openid-race-phone-a", "synthetic-openid-race-phone-b")
                .contains(memberUserMapper.selectById(legacy.getId()).getRoutineOpenid()));
        assertEquals(1, claimCount(TENANT_A));
    }

    @Test
    void mysqlUniqueIndexAllowsOnlyOneMemberToOwnTheSameOpenId() throws Exception {
        String openid = "synthetic-openid-race-shared-001";
        String mobileA = "00000000012";
        String mobileB = "00000000013";
        MemberUserDO legacyA = legacyUser(710601L, mobileA, "legacy-member-race-openid-a", TENANT_A);
        MemberUserDO legacyB = legacyUser(710602L, mobileB, "legacy-member-race-openid-b", TENANT_A);
        memberUserMapper.insert(legacyA);
        memberUserMapper.insert(legacyB);
        stubPhoneAuthorization(mobileA, openid, "synthetic-encrypted-race-openid-a",
                "synthetic-iv-race-openid-a");
        stubPhoneAuthorization(mobileB, openid, "synthetic-encrypted-race-openid-b",
                "synthetic-iv-race-openid-b");
        stubTokenIssuanceRequiringTransaction();

        int successes = runTwoPhoneLogins(
                new LoginInput("synthetic-encrypted-race-openid-a", "synthetic-iv-race-openid-a", openid),
                new LoginInput("synthetic-encrypted-race-openid-b", "synthetic-iv-race-openid-b", openid));

        assertEquals(1, successes);
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM yshop_user WHERE routine_openid = ?", Integer.class, openid));
        assertEquals(1, claimCount(TENANT_A));
    }

    private void stubPhoneAuthorization(String mobile, String openid, String encryptedData, String iv) {
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        String sessionKey = "synthetic-session-" + openid;
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(appId);
        when(miniRedisDAO.getVerifiedSessionKey(appId, openid)).thenReturn(sessionKey);
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);

        WxMaPhoneNumberInfo phoneInfo = new WxMaPhoneNumberInfo();
        phoneInfo.setPhoneNumber(mobile);
        phoneInfo.setWatermark(new Watermark("synthetic-watermark", appId));
        when(wxMaUserService.getPhoneNoInfo(sessionKey, encryptedData, iv)).thenReturn(phoneInfo);
    }

    private void stubRedisForSyntheticAttempts() {
        when(miniRedisDAO.reserveVerifiedOpenIdAttempt(anyString(), any(), anyString(), any(Duration.class)))
                .thenAnswer(invocation -> "synthetic-attempt-" + UUID.randomUUID());
        when(miniRedisDAO.bindVerifiedOpenIdAttempt(anyString(), any(), anyString(), anyString(),
                any(Duration.class))).thenReturn(true);
        when(miniRedisDAO.completeVerifiedOpenIdAttempt(anyString(), any(), anyString(), anyString()))
                .thenReturn(true);
        when(miniRedisDAO.releaseVerifiedOpenIdAttempt(anyString(), any(), anyString(), anyString()))
                .thenReturn(true);
        when(miniRedisDAO.reserveVerifiedOpenId(anyString(), any(), anyString(), any(Duration.class)))
                .thenReturn(true);
        when(miniRedisDAO.bindVerifiedOpenId(anyString(), any(), anyString(), any(Duration.class)))
                .thenReturn(true);
    }

    private void stubTokenIssuanceRequiringTransaction() {
        when(oauth2TokenApi.createAccessToken(any(OAuth2AccessTokenCreateReqDTO.class)))
                .thenAnswer(invocation -> {
                    assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                    Long userId = ((OAuth2AccessTokenCreateReqDTO) invocation.getArgument(0)).getUserId();
                    return new OAuth2AccessTokenRespDTO().setUserId(userId)
                            .setAccessToken("synthetic-access-token-" + UUID.randomUUID())
                            .setRefreshToken("synthetic-refresh-token")
                            .setExpiresTime(LocalDateTime.now().plusHours(1));
                });
    }

    private int runTwoPhoneLogins(LoginInput first, LoginInput second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> firstResult = executor.submit(() -> runAfterBarrier(ready, start, first));
            Future<Boolean> secondResult = executor.submit(() -> runAfterBarrier(ready, start, second));
            assertTrue(ready.await(15, TimeUnit.SECONDS));
            start.countDown();
            return (firstResult.get(45, TimeUnit.SECONDS) ? 1 : 0)
                    + (secondResult.get(45, TimeUnit.SECONDS) ? 1 : 0);
        } finally {
            start.countDown();
            executor.shutdownNow();
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Synthetic MySQL race workers did not terminate");
            }
        }
    }

    private boolean runAfterBarrier(CountDownLatch ready, CountDownLatch start, LoginInput input) throws Exception {
        TenantContextHolder.clear();
        try {
            TenantContextHolder.setTenantId(TENANT_A);
            setSyntheticRequestContext();
            ready.countDown();
            if (!start.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("synthetic MySQL race did not start");
            }
            authService.weixinMiniAppLogin3(input.encryptedData(), input.iv(), input.openid(), null);
            return true;
        } catch (ServiceException expectedRejection) {
            if (!Objects.equals(expectedRejection.getCode(),
                    ErrorCodeConstants.MINI_AUTH_LOGIN_BAD2.getCode())) {
                throw expectedRejection;
            }
            return false;
        } finally {
            TenantContextHolder.clear();
            RequestContextHolder.resetRequestAttributes();
        }
    }

    private static void setSyntheticRequestContext() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("User-Agent", "synthetic-legacy-member-mysql-test");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private MemberUserDO legacyUser(long id, String mobile, String legacyMemberId, long tenantId) {
        MemberUserDO user = new MemberUserDO();
        user.setId(id);
        user.setTenantId(tenantId);
        user.setMobile(mobile);
        user.setUsername("synthetic-user-" + id);
        user.setNickname("synthetic legacy member");
        user.setPassword("synthetic-password-hash");
        user.setStatus(CommonStatusEnum.ENABLE.getStatus());
        user.setLoginType("h5");
        user.setOpenid(null);
        user.setRoutineOpenid(null);
        user.setLegacySource("legacy_h5");
        user.setLegacyMemberId(legacyMemberId);
        user.setLegacyImportBatch("synthetic-batch-001");
        user.setNowMoney(new BigDecimal("0.00"));
        user.setIntegral(new BigDecimal("0.00"));
        user.setDeleted(false);
        return user;
    }

    private void insertBareUser(long id, long tenantId, String mobile, String openid) {
        jdbcTemplate.update("""
                INSERT INTO yshop_user (id, tenant_id, mobile, routine_openid, status, deleted)
                VALUES (?, ?, ?, ?, ?, 0)
                """, id, tenantId, mobile, openid, CommonStatusEnum.ENABLE.getStatus());
    }

    private void insertBareClaim(long memberUserId, long tenantId, String source,
                                 String legacyMemberId, String batch) {
        jdbcTemplate.update("""
                INSERT INTO yshop_member_legacy_claim (
                    tenant_id, member_user_id, legacy_source, legacy_member_id,
                    legacy_import_batch, claim_channel, claimed_at)
                VALUES (?, ?, ?, ?, ?, ?, NOW(6))
                """, tenantId, memberUserId, source, legacyMemberId, batch, "synthetic_test");
    }

    private int claimCount(long tenantId) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM yshop_member_legacy_claim WHERE tenant_id = ?",
                Integer.class, tenantId);
    }

    private LegacyMetadata readLegacyMetadata(long userId) {
        return jdbcTemplate.queryForObject(
                "SELECT legacy_source, legacy_member_id, legacy_import_batch"
                        + " FROM yshop_user WHERE id = ?",
                (resultSet, rowNumber) -> new LegacyMetadata(
                        resultSet.getString("legacy_source"),
                        resultSet.getString("legacy_member_id"),
                        resultSet.getString("legacy_import_batch")),
                userId);
    }

    private record LegacyMetadata(String source, String memberId, String importBatch) {
    }

    private static synchronized String prepareIsolatedSchema() {
        if (schemaCreated && schemaName != null && bootstrapConnection != null) return schemaName;

        if (!"true".equals(System.getProperty("legacy.member.audit.enabled"))) {
            throw new IllegalStateException("Isolated MySQL audit is not explicitly enabled");
        }
        String jdbcUrl = System.getProperty("legacy.member.audit.jdbc-url");
        if (!REQUIRED_URL.equals(jdbcUrl)) {
            throw new IllegalStateException("Isolated MySQL audit URL is not the approved loopback endpoint");
        }
        String expectedDatadir = requiredProperty("legacy.member.audit.expected-datadir");
        String expectedUuid = requiredProperty("legacy.member.audit.expected-server-uuid");
        expectedDataDirectory = normalizedAbsolutePath(expectedDatadir);
        expectedServerUuid = requireUuid(expectedUuid);
        schemaName = SCHEMA_PREFIX + UUID.randomUUID().toString().replace("-", "");

        try {
            bootstrapConnection = DriverManager.getConnection(REQUIRED_URL, rootConnectionProperties());
            verifyServerIdentity(bootstrapConnection);

            try (Statement statement = bootstrapConnection.createStatement()) {
                statement.execute("CREATE DATABASE " + schemaName
                        + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
                schemaCreated = true;
                registerSchemaCleanupShutdownHook();
                statement.execute("USE " + schemaName);
            }
            return schemaName;
        } catch (Throwable setupFailure) {
            cleanupAfterFailedSetup(setupFailure);
            if (setupFailure instanceof RuntimeException runtimeException) throw runtimeException;
            throw new IllegalStateException("Could not prepare the isolated MySQL schema", setupFailure);
        }
    }

    private static Properties rootConnectionProperties() {
        Properties properties = new Properties();
        properties.setProperty("user", "root");
        properties.setProperty("password", "");
        properties.setProperty("sslMode", "DISABLED");
        properties.setProperty("allowPublicKeyRetrieval", "true");
        properties.setProperty("connectTimeout", "5000");
        properties.setProperty("socketTimeout", "15000");
        return properties;
    }

    private static void verifyServerIdentity(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
             ResultSet identity = statement.executeQuery("SELECT @@port, @@datadir, @@server_uuid")) {
            if (!identity.next()
                    || identity.getInt(1) != 49406
                    || !expectedDataDirectory.equals(normalizedAbsolutePath(identity.getString(2)))
                    || !expectedServerUuid.equalsIgnoreCase(requireUuid(identity.getString(3)))) {
                throw new IllegalStateException("MySQL identity did not match the supplied isolated instance");
            }
        }
    }

    private static Path normalizedAbsolutePath(String value) {
        Path path = Path.of(value);
        if (!path.isAbsolute()) {
            throw new IllegalStateException("Expected MySQL datadir must be an absolute path");
        }
        return path.toAbsolutePath().normalize();
    }

    private static String requireUuid(String value) {
        if (value == null || !value.matches("(?i)[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")) {
            throw new IllegalStateException("Expected a canonical MySQL server UUID");
        }
        return UUID.fromString(value).toString();
    }

    private static String requiredProperty(String name) {
        String value = System.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Required MySQL audit identity property is missing");
        }
        return value.strip();
    }

    private static String schemaJdbcUrl(String schema) {
        if (schema == null || !schema.matches("river_member_claim_[0-9a-f]{32}")) {
            throw new IllegalStateException("Refusing an unowned MySQL schema name");
        }
        return "jdbc:mysql://127.0.0.1:49406/" + schema
                + "?sslMode=DISABLED&allowPublicKeyRetrieval=true&connectTimeout=5000"
                + "&socketTimeout=15000&serverTimezone=UTC";
    }

    private static void registerSchemaCleanupShutdownHook() {
        if (schemaCleanupShutdownHook != null) return;
        Thread hook = new Thread(LegacyMemberClaimMySqlIntegrationTest::cleanupAtShutdown,
                "legacy-member-claim-mysql-schema-cleanup");
        Runtime.getRuntime().addShutdownHook(hook);
        schemaCleanupShutdownHook = hook;
    }

    private static void cleanupAtShutdown() {
        try {
            if (!schemaCreated || schemaName == null
                    || !schemaName.matches("river_member_claim_[0-9a-f]{32}")) {
                return;
            }
            if (bootstrapConnection == null || bootstrapConnection.isClosed()) {
                bootstrapConnection = DriverManager.getConnection(REQUIRED_URL, rootConnectionProperties());
                verifyServerIdentity(bootstrapConnection);
            }
            dropGeneratedSchemaIfOwned();
        } catch (Throwable ignoredCleanupFailure) {
            // The hook never prints database or identity details.
        } finally {
            try {
                closeBootstrapConnection(null);
            } catch (Throwable ignoredCloseFailure) {
                // JVM shutdown cleanup is best effort after the verified DROP attempt.
            }
        }
    }

    private static void cleanupAfterFailedSetup(Throwable originalFailure) {
        try {
            dropGeneratedSchemaIfOwned();
        } catch (Throwable cleanupFailure) {
            originalFailure.addSuppressed(cleanupFailure);
        } finally {
            if (!schemaCreated) removeSchemaCleanupShutdownHook();
            closeBootstrapConnection(originalFailure);
        }
    }

    private static void dropGeneratedSchemaIfOwned() throws SQLException {
        if (!schemaCreated || schemaName == null
                || !schemaName.matches("river_member_claim_[0-9a-f]{32}")
                || bootstrapConnection == null || bootstrapConnection.isClosed()) {
            return;
        }
        try (Statement statement = bootstrapConnection.createStatement()) {
            statement.execute("USE information_schema");
            statement.execute("DROP DATABASE IF EXISTS " + schemaName);
        }
        schemaCreated = false;
    }

    private static void removeSchemaCleanupShutdownHook() {
        if (schemaCleanupShutdownHook == null) return;
        try {
            Runtime.getRuntime().removeShutdownHook(schemaCleanupShutdownHook);
            schemaCleanupShutdownHook = null;
        } catch (IllegalStateException shutdownAlreadyStarted) {
            // The shutdown hook itself will finish cleanup.
        }
    }

    private static void closeBootstrapConnection(Throwable originalFailure) {
        if (bootstrapConnection == null) return;
        try {
            bootstrapConnection.close();
        } catch (SQLException closeFailure) {
            if (originalFailure != null) {
                originalFailure.addSuppressed(closeFailure);
            } else {
                throw new IllegalStateException("Could not close isolated MySQL bootstrap connection",
                        closeFailure);
            }
        } finally {
            bootstrapConnection = null;
        }
    }

    @SpringBootConfiguration
    @Import({
            YshopDataSourceAutoConfiguration.class,
            DataSourceAutoConfiguration.class,
            DataSourceTransactionManagerAutoConfiguration.class,
            DruidDataSourceAutoConfigure.class,
            YshopMybatisAutoConfiguration.class,
            MybatisPlusAutoConfiguration.class,
            MemberAuthServiceImpl.class,
            MemberUserServiceImpl.class,
            TenantInterceptorTestConfiguration.class
    })
    static class TestApplication {
    }

    @org.springframework.context.annotation.Configuration(proxyBeanMethods = false)
    static class TenantInterceptorTestConfiguration {
        @Bean
        TenantLineInnerInterceptor testTenantLineInnerInterceptor(MybatisPlusInterceptor interceptor) {
            TenantLineInnerInterceptor tenantInterceptor = new TenantLineInnerInterceptor(
                    new TenantDatabaseInterceptor(new TenantProperties()));
            MyBatisUtils.addInterceptor(interceptor, tenantInterceptor, 0);
            return tenantInterceptor;
        }
    }

    private record LoginInput(String encryptedData, String iv, String openid) {
    }
}
