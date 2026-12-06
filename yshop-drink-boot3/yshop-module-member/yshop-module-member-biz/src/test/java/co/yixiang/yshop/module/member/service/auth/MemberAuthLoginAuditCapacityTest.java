package co.yixiang.yshop.module.member.service.auth;

import cn.binarywang.wx.miniapp.api.WxMaService;
import cn.binarywang.wx.miniapp.api.WxMaUserService;
import cn.binarywang.wx.miniapp.bean.WxMaPhoneNumberInfo;
import cn.binarywang.wx.miniapp.bean.Watermark;
import me.chanjar.weixin.mp.api.WxMpService;
import co.yixiang.yshop.framework.common.enums.CommonStatusEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.redis.config.YshopRedisAutoConfiguration;
import co.yixiang.yshop.framework.test.core.ut.BaseDbAndRedisUnitTest;
import co.yixiang.yshop.framework.tenant.core.context.TenantContextHolder;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppAuthSmsLoginReqVO;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppAuthLoginReqVO;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.dal.redis.order.MiniRedisDAO;
import co.yixiang.yshop.module.member.dal.mysql.user.MemberUserMapper;
import co.yixiang.yshop.module.member.enums.ErrorCodeConstants;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.system.api.oauth2.OAuth2TokenApi;
import co.yixiang.yshop.module.system.api.sms.SmsCodeApi;
import co.yixiang.yshop.module.system.api.social.SocialUserApi;
import co.yixiang.yshop.module.system.api.logger.LoginLogApiImpl;
import co.yixiang.yshop.module.system.dal.dataobject.logger.LoginLogDO;
import co.yixiang.yshop.module.system.dal.mysql.logger.LoginLogMapper;
import co.yixiang.yshop.module.system.enums.logger.LoginLogTypeEnum;
import co.yixiang.yshop.module.system.enums.logger.LoginResultEnum;
import co.yixiang.yshop.module.system.service.logger.LoginLogServiceImpl;
import co.yixiang.yshop.module.system.api.oauth2.dto.OAuth2AccessTokenCreateReqDTO;
import com.alibaba.druid.pool.DruidDataSource;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.function.Consumer;

import static co.yixiang.yshop.framework.test.core.util.RandomUtils.randomPojo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@Import({
        MemberAuthServiceImpl.class,
        LoginLogApiImpl.class,
        LoginLogServiceImpl.class,
        YshopRedisAutoConfiguration.class
})
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:member_auth_login_audit_capacity;MODE=MYSQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.type=com.alibaba.druid.pool.DruidDataSource",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
class MemberAuthLoginAuditCapacityTest extends BaseDbAndRedisUnitTest {

    @Resource private MemberAuthServiceImpl authService;
    @Resource private DataSource dataSource;
    @Resource private MemberUserMapper memberUserMapper;
    @Resource private LoginLogMapper loginLogMapper;

    @MockitoBean private MemberUserService userService;
    @MockitoBean private SmsCodeApi smsCodeApi;
    @MockitoBean private SocialUserApi socialUserApi;
    @MockitoBean private OAuth2TokenApi oauth2TokenApi;
    @MockitoBean private WxMaService wxMaService;
    @MockitoBean private WxMaUserService wxMaUserService;
    @MockitoBean private WxMpService mpService;
    @MockitoBean private PasswordEncoder passwordEncoder;
    @MockitoBean private MiniRedisDAO miniRedisDAO;
    @MockitoBean private WechatMiniProgramLoginConfig miniProgramLoginConfig;

    private JdbcTemplate jdbcTemplate;
    private DruidDataSource pool;

    @BeforeEach
    void prepareIsolatedDatabaseAndOneConnectionPool() throws java.sql.SQLException {
        TenantContextHolder.setTenantId(0L);
        jdbcTemplate = new JdbcTemplate(dataSource);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS yshop_user (
                    id BIGINT PRIMARY KEY,
                    username VARCHAR(255), password VARCHAR(255), real_name VARCHAR(25),
                    birthday VARCHAR(100), card_id VARCHAR(20), mark VARCHAR(255),
                    partner_id INT, group_id INT, nickname VARCHAR(100), avatar VARCHAR(256),
                    mobile VARCHAR(15), login_date TIMESTAMP, login_ip VARCHAR(255),
                    register_ip VARCHAR(255), add_ip VARCHAR(100), creator VARCHAR(64),
                    create_time TIMESTAMP, updater VARCHAR(64), update_time TIMESTAMP,
                    last_ip VARCHAR(100), now_money DECIMAL(8,2), brokerage_price DECIMAL(8,2),
                    integral DECIMAL(8,2), sign_num INT, status TINYINT, level TINYINT,
                    spread_uid BIGINT, spread_time TIMESTAMP, user_type VARCHAR(32),
                    is_promoter TINYINT, pay_count INT, spread_count INT, addres VARCHAR(255),
                    adminid INT, login_type VARCHAR(36), openid VARCHAR(100),
                    routine_openid VARCHAR(100), legacy_source VARCHAR(32),
                    legacy_member_id VARCHAR(128), legacy_import_batch VARCHAR(128),
                    gender TINYINT, wx_profile CLOB,
                    tenant_id BIGINT, deleted BIT
                )
                """);
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS yshop_member_legacy_claim (
                    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                    tenant_id BIGINT NOT NULL DEFAULT 0,
                    member_user_id BIGINT NOT NULL,
                    legacy_source VARCHAR(32) NOT NULL,
                    legacy_member_id VARCHAR(128) NOT NULL,
                    legacy_import_batch VARCHAR(128) NOT NULL,
                    claim_channel VARCHAR(32) NOT NULL,
                    claimed_at TIMESTAMP NOT NULL,
                    CONSTRAINT uk_legacy_claim_member UNIQUE (member_user_id),
                    CONSTRAINT uk_legacy_claim_source_member
                        UNIQUE (tenant_id, legacy_source, legacy_member_id)
                )
                """);
        jdbcTemplate.update("DELETE FROM yshop_member_legacy_claim");
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS system_login_log (
                    id BIGINT GENERATED BY DEFAULT AS IDENTITY PRIMARY KEY,
                    log_type BIGINT NOT NULL,
                    user_id BIGINT NOT NULL DEFAULT 0,
                    user_type TINYINT NOT NULL,
                    trace_id VARCHAR(64) NOT NULL DEFAULT '',
                    username VARCHAR(50) NOT NULL DEFAULT '',
                    result TINYINT NOT NULL,
                    user_ip VARCHAR(50) NOT NULL,
                    user_agent VARCHAR(512) NOT NULL,
                    creator VARCHAR(64) DEFAULT '',
                    create_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    updater VARCHAR(64) DEFAULT '',
                    update_time TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                    deleted BOOLEAN NOT NULL DEFAULT FALSE
                )
                """);
        jdbcTemplate.update("DELETE FROM yshop_user");
        jdbcTemplate.update("DELETE FROM system_login_log");

        pool = dataSource.unwrap(DruidDataSource.class);
        pool.setMinIdle(1);
        pool.setMaxWait(300);
        pool.setMaxActive(1);
        pool.shrink(false);
        assertEquals(1, pool.getMaxActive());
        assertEquals(300, pool.getMaxWait());

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("User-Agent", "isolated-member-login-audit-test");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
        TenantContextHolder.clear();
    }

    @Test
    void disabledSmsLoginPersistsAuditAfterAuthenticationRollbackWithOneConnection() {
        String mobile = "audit-sms-001";
        MemberUserDO disabledUser = disabledUser(mobile, null, "sms-before-auth");
        memberUserMapper.insert(disabledUser);

        assertEquals(0, auditRows(disabledUser.getId(), mobile).size());
        var failure = assertThrows(RuntimeException.class,
                () -> authService.smsLogin(AppAuthSmsLoginReqVO.builder()
                        .mobile(mobile).code("synthetic-sms-code").from("routine").build()));

        assertFalse(hasPoolAcquisitionTimeout(failure));
        assertTrue(failure instanceof ServiceException);
        assertEquals(ErrorCodeConstants.AUTH_LOGIN_USER_DISABLED.getCode(), ((ServiceException) failure).getCode());
        assertDisabledAudit(disabledUser.getId(), mobile, LoginLogTypeEnum.LOGIN_SMS.getType());
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        assertEquals(0, pool.getActiveCount());
        verify(oauth2TokenApi, never()).createAccessToken(any(OAuth2AccessTokenCreateReqDTO.class));
    }

    @Test
    void disabledPhoneAuthorizationPersistsAuditAfterAuthenticationRollbackWithOneConnection() throws Exception {
        String mobile = "audit-mini-001";
        String openid = "synthetic-mini-openid";
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        MemberUserDO disabledUser = disabledUser(mobile, null, "mini-before-auth");
        memberUserMapper.insert(disabledUser);

        when(miniProgramLoginConfig.configuredAppId()).thenReturn(appId);
        when(miniRedisDAO.getVerifiedSessionKey(appId, openid)).thenReturn("synthetic-session-key");
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        WxMaPhoneNumberInfo phone = new WxMaPhoneNumberInfo();
        phone.setPhoneNumber(mobile);
        phone.setWatermark(new Watermark("synthetic-watermark", appId));
        when(wxMaUserService.getPhoneNoInfo("synthetic-session-key", "synthetic-encrypted-data", "synthetic-iv"))
                .thenReturn(phone);
        when(miniRedisDAO.reserveVerifiedOpenId(appId, disabledUser.getId(), openid, Duration.ofMinutes(10)))
                .thenReturn(true);

        assertEquals(0, auditRows(disabledUser.getId(), mobile).size());
        ServiceException failure = assertThrows(ServiceException.class,
                () -> authService.weixinMiniAppLogin3("synthetic-encrypted-data", "synthetic-iv", openid, null));

        assertEquals(ErrorCodeConstants.MINI_AUTH_LOGIN_BAD2.getCode(), failure.getCode());
        assertDisabledAudit(disabledUser.getId(), mobile, LoginLogTypeEnum.LOGIN_SOCIAL.getType());
        MemberUserDO after = memberUserMapper.selectById(disabledUser.getId());
        assertEquals(CommonStatusEnum.DISABLE.getStatus(), after.getStatus());
        assertEquals(null, after.getRoutineOpenid());
        assertEquals("mini-before-auth", after.getNickname());
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        assertEquals(0, pool.getActiveCount());
        verify(oauth2TokenApi, never()).createAccessToken(any(OAuth2AccessTokenCreateReqDTO.class));
    }

    @Test
    void disabledPhoneAuthorizationExposesFailureAuditWriteAfterRollback() throws Exception {
        String mobile = "audit-mini-002";
        String openid = "synthetic-mini-audit-failure-openid";
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        MemberUserDO disabledUser = disabledUser(mobile, "legacy-mini-openid", "mini-before-audit-failure");
        memberUserMapper.insert(disabledUser);

        when(miniProgramLoginConfig.configuredAppId()).thenReturn(appId);
        when(miniRedisDAO.getVerifiedSessionKey(appId, openid)).thenReturn("synthetic-audit-failure-session-key");
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        WxMaPhoneNumberInfo phone = new WxMaPhoneNumberInfo();
        phone.setPhoneNumber(mobile);
        phone.setWatermark(new Watermark("synthetic-audit-failure-watermark", appId));
        when(wxMaUserService.getPhoneNoInfo("synthetic-audit-failure-session-key",
                "synthetic-audit-failure-encrypted-data", "synthetic-audit-failure-iv")).thenReturn(phone);
        when(miniRedisDAO.reserveVerifiedOpenId(appId, disabledUser.getId(), openid, Duration.ofMinutes(10)))
                .thenReturn(true);

        int disabledResult = LoginResultEnum.USER_DISABLED.getResult();
        String constraintName = "reject_disabled_login_audit_result";
        jdbcTemplate.execute("ALTER TABLE system_login_log ADD CONSTRAINT " + constraintName
                + " CHECK (result <> " + disabledResult + ")");
        try {
            assertEquals(0, auditRows(disabledUser.getId(), mobile).size());
            RuntimeException failure = assertThrows(RuntimeException.class,
                    () -> authService.weixinMiniAppLogin3("synthetic-audit-failure-encrypted-data",
                            "synthetic-audit-failure-iv", openid, null));

            assertFalse(failure instanceof ServiceException);
            assertFalse(hasPoolAcquisitionTimeout(failure));
            assertEquals("login audit write failed", failure.getMessage());
            assertNull(failure.getCause());
            assertEquals(0, failure.getSuppressed().length);
            assertEquals(0, auditRows(disabledUser.getId(), mobile).size());
            MemberUserDO after = memberUserMapper.selectById(disabledUser.getId());
            assertEquals(CommonStatusEnum.DISABLE.getStatus(), after.getStatus());
            assertEquals("legacy-mini-openid", after.getRoutineOpenid());
            assertEquals("mini-before-audit-failure", after.getNickname());
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            assertEquals(0, pool.getActiveCount());
            verify(oauth2TokenApi, never()).createAccessToken(any(OAuth2AccessTokenCreateReqDTO.class));
        } finally {
            jdbcTemplate.execute("ALTER TABLE system_login_log DROP CONSTRAINT " + constraintName);
        }
    }

    @Test
    void disabledPasswordLoginRacePersistsAuditAfterHelperTransactionWithOneConnection() {
        String mobile = "13800000991";
        MemberUserDO disabledUser = disabledUser(mobile, null, "password-before-auth");
        memberUserMapper.insert(disabledUser);
        MemberUserDO staleEnabledUser = randomPojo(MemberUserDO.class,
                user -> user.setId(disabledUser.getId()),
                user -> user.setMobile(mobile),
                user -> user.setPassword("synthetic-password"),
                user -> user.setStatus(CommonStatusEnum.ENABLE.getStatus()));
        when(userService.getUserByMobile(mobile)).thenReturn(staleEnabledUser);
        when(userService.isPasswordMatch("synthetic-password", "synthetic-password")).thenReturn(true);

        assertEquals(0, auditRows(disabledUser.getId(), mobile).size());
        ServiceException failure = assertThrows(ServiceException.class,
                () -> authService.login(AppAuthLoginReqVO.builder()
                        .mobile(mobile).password("synthetic-password").build()));

        assertEquals(ErrorCodeConstants.AUTH_LOGIN_USER_DISABLED.getCode(), failure.getCode());
        assertDisabledAudit(disabledUser.getId(), mobile, LoginLogTypeEnum.LOGIN_MOBILE.getType());
        assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
        assertEquals(0, pool.getActiveCount());
        verify(oauth2TokenApi, never()).createAccessToken(any(OAuth2AccessTokenCreateReqDTO.class));
    }

    private MemberUserDO disabledUser(String mobile, String openid, String nickname) {
        return randomPojo(MemberUserDO.class,
                user -> user.setMobile(mobile),
                user -> user.setRoutineOpenid(openid),
                user -> user.setTenantId(0L),
                user -> user.setNickname(nickname),
                user -> user.setStatus(CommonStatusEnum.DISABLE.getStatus()),
                user -> user.setPassword("synthetic-password"),
                user -> user.setNowMoney(BigDecimal.ZERO),
                user -> user.setBrokeragePrice(BigDecimal.ZERO),
                user -> user.setIntegral(BigDecimal.ZERO),
                user -> user.setLevel(0),
                user -> user.setIsPromoter(0),
                user -> user.setGender(0));
    }

    private List<LoginLogDO> auditRows(Long userId, String mobile) {
        return loginLogMapper.selectList(new LambdaQueryWrapper<LoginLogDO>()
                .eq(LoginLogDO::getUserId, userId)
                .eq(LoginLogDO::getUsername, mobile));
    }

    private void assertDisabledAudit(Long userId, String mobile, Integer logType) {
        List<LoginLogDO> rows = auditRows(userId, mobile);
        assertEquals(1, rows.size());
        assertEquals(logType, rows.get(0).getLogType());
        assertEquals(LoginResultEnum.USER_DISABLED.getResult(), rows.get(0).getResult());
    }

    private boolean hasPoolAcquisitionTimeout(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof com.alibaba.druid.pool.GetConnectionTimeoutException) {
                return true;
            }
        }
        return false;
    }

}
