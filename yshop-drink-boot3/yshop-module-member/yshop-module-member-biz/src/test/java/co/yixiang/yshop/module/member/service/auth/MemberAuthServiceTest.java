package co.yixiang.yshop.module.member.service.auth;

import cn.binarywang.wx.miniapp.api.WxMaService;
import cn.binarywang.wx.miniapp.api.WxMaUserService;
import cn.binarywang.wx.miniapp.bean.WxMaJscode2SessionResult;
import cn.binarywang.wx.miniapp.bean.WxMaPhoneNumberInfo;
import cn.binarywang.wx.miniapp.bean.Watermark;
import me.chanjar.weixin.common.bean.WxOAuth2UserInfo;
import me.chanjar.weixin.common.bean.oauth2.WxOAuth2AccessToken;
import me.chanjar.weixin.common.service.WxOAuth2Service;
import me.chanjar.weixin.mp.api.WxMpService;
import co.yixiang.yshop.framework.common.enums.CommonStatusEnum;
import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.common.util.collection.ArrayUtils;
import co.yixiang.yshop.framework.redis.config.YshopRedisAutoConfiguration;
import co.yixiang.yshop.framework.test.core.ut.BaseDbAndRedisUnitTest;
import co.yixiang.yshop.framework.tenant.core.context.TenantContextHolder;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppAuthLoginReqVO;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppAuthUpdatePasswordReqVO;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppAuthSmsLoginReqVO;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppAuthLoginRespVO;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppWeixinMiniLoginVO;
import co.yixiang.yshop.module.member.dal.dataobject.legacyclaim.MemberLegacyClaimDO;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.dal.redis.order.MiniRedisDAO;
import co.yixiang.yshop.module.member.dal.mysql.user.MemberUserMapper;
import co.yixiang.yshop.module.member.enums.ErrorCodeConstants;
import co.yixiang.yshop.module.member.enums.LoginTypeEnum;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.system.api.oauth2.dto.OAuth2AccessTokenRespDTO;
import co.yixiang.yshop.module.system.api.oauth2.dto.OAuth2AccessTokenCreateReqDTO;
import co.yixiang.yshop.module.system.api.oauth2.OAuth2TokenApi;
import co.yixiang.yshop.module.system.enums.oauth2.OAuth2ClientConstants;
import co.yixiang.yshop.module.system.api.logger.LoginLogApi;
import co.yixiang.yshop.module.system.api.sms.SmsCodeApi;
import co.yixiang.yshop.module.system.api.social.SocialUserApi;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static co.yixiang.yshop.framework.test.core.util.RandomUtils.randomPojo;
import static co.yixiang.yshop.framework.test.core.util.RandomUtils.randomString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

// TODO @yshop：单测的 review，等逻辑都达成一致后
/**
 * {@link MemberAuthService} 的单元测试类
 *
 * @author 宋天
 */
@Import({MemberAuthServiceImpl.class, YshopRedisAutoConfiguration.class})
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:member_auth_service_test;MODE=MYSQL;DATABASE_TO_UPPER=false;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password="
})
public class MemberAuthServiceTest extends BaseDbAndRedisUnitTest {

    // TODO @yshop：登录相关的单测，待补全

    @Resource
    private MemberAuthServiceImpl authService;

    @MockitoBean
    private MemberUserService userService;
    @MockitoBean
    private SmsCodeApi smsCodeApi;
    @MockitoBean
    private LoginLogApi loginLogApi;
    @MockitoBean
    private OAuth2TokenApi oauth2TokenApi;
    @MockitoBean
    private SocialUserApi socialUserApi;
    @MockitoBean
    private WxMaService wxMaService;
    @MockitoBean
    private WxMaUserService wxMaUserService;
    @MockitoBean
    private WxMpService mpService;
    @MockitoBean
    private PasswordEncoder passwordEncoder;
    @MockitoBean
    private MiniRedisDAO miniRedisDAO;
    @MockitoBean
    private WechatMiniProgramLoginConfig miniProgramLoginConfig;

    @Resource
    private DataSource dataSource;

    private JdbcTemplate jdbcTemplate;

    @Resource
    private MemberUserMapper memberUserMapper;

    @BeforeEach
    void createIsolatedLegacyUserTable() {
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
                    tenant_id BIGINT, deleted BIT,
                    CONSTRAINT uk_yshop_user_mobile UNIQUE (mobile),
                    CONSTRAINT uk_yshop_user_routine_openid UNIQUE (routine_openid)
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
        jdbcTemplate.update("DELETE FROM yshop_user");
    }

    @AfterEach
    void clearTenantContext() {
        TenantContextHolder.clear();
    }

    @Test
    public void testUpdatePassword_success(){
        // 准备参数
        MemberUserDO userDO = randomUserDO();
        memberUserMapper.insert(userDO);

        // 新密码
        String newPassword = randomString();

        // 请求实体
        AppAuthUpdatePasswordReqVO reqVO = AppAuthUpdatePasswordReqVO.builder()
                .oldPassword(userDO.getPassword())
                .password(newPassword)
                .build();

        // 测试桩
        // 这两个相等是为了返回ture这个结果
        when(passwordEncoder.matches(reqVO.getOldPassword(),reqVO.getOldPassword())).thenReturn(true);
        when(passwordEncoder.encode(newPassword)).thenReturn(newPassword);

        // 更新用户密码
        authService.updatePassword(userDO.getId(), reqVO);
        assertEquals(memberUserMapper.selectById(userDO.getId()).getPassword(),newPassword);
    }

    @Test
    public void testUpdatePassword_rejectsWrongOldPassword() {
        MemberUserDO userDO = randomUserDO();
        memberUserMapper.insert(userDO);
        String storedPassword = memberUserMapper.selectById(userDO.getId()).getPassword();

        AppAuthUpdatePasswordReqVO reqVO = AppAuthUpdatePasswordReqVO.builder()
                .oldPassword(storedPassword + "-wrong")
                .password(randomString())
                .build();
        when(passwordEncoder.matches(reqVO.getOldPassword(), storedPassword)).thenReturn(false);

        ServiceException error = assertThrows(ServiceException.class,
                () -> authService.updatePassword(userDO.getId(), reqVO));

        assertEquals(ErrorCodeConstants.USER_PASSWORD_FAILED.getCode(), error.getCode());
        assertEquals(storedPassword, memberUserMapper.selectById(userDO.getId()).getPassword());
        verify(passwordEncoder, never()).encode(anyString());
    }

    @Test
    void smsLoginUsesVerifiedMobileAndIgnoresAnotherUsersOpenId() {
        MemberUserDO ownMobile = randomUserDO(row -> row.setMobile("13800000091"));
        MemberUserDO openIdOwner = randomUserDO(row -> row.setMobile("13800000092"),
                row -> row.setRoutineOpenid("client-supplied-other-openid"));
        memberUserMapper.insert(ownMobile);
        memberUserMapper.insert(openIdOwner);
        stubTokenIssuanceRequiringTransaction();

        AppAuthSmsLoginReqVO request = AppAuthSmsLoginReqVO.builder()
                .mobile("13800000091").code("1234").from("routine")
                .openid("client-supplied-other-openid").build();
        AppAuthLoginRespVO result = authService.smsLogin(request);

        assertEquals(ownMobile.getId(), result.getUserId());
        assertEquals("13800000091", memberUserMapper.selectById(ownMobile.getId()).getMobile());
        assertEquals("client-supplied-other-openid", memberUserMapper.selectById(openIdOwner.getId()).getRoutineOpenid());
        verify(smsCodeApi).useSmsCode(any());
        verify(userService, never()).updateById(any(MemberUserDO.class));
        verify(miniRedisDAO, never()).bindVerifiedOpenId(anyString(), any(), anyString(), any(Duration.class));
    }

    @Test
    void smsLoginDoesNotBindClientOpenIdForNewUser() {
        String mobile = "13800000093";
        MemberUserDO created = randomUserDO(row -> row.setMobile(mobile), row -> row.setRoutineOpenid(null));
        when(userService.createUserIfAbsent(eq(mobile), org.mockito.ArgumentMatchers.nullable(String.class), eq("routine")))
                .thenAnswer(invocation -> {
                    memberUserMapper.insert(created);
                    return created;
                });
        stubTokenIssuanceRequiringTransaction();

        AppAuthLoginRespVO result = authService.smsLogin(AppAuthSmsLoginReqVO.builder()
                .mobile(mobile).code("5678").from("routine").openid("untrusted-openid").build());

        assertEquals(created.getId(), result.getUserId());
        assertEquals(mobile, created.getMobile());
        assertNull(created.getRoutineOpenid());
        verify(userService).createUserIfAbsent(eq(mobile), any(), eq("routine"));
        verify(userService, never()).updateById(any(MemberUserDO.class));
        verify(miniRedisDAO, never()).bindVerifiedOpenId(anyString(), any(), anyString(), any(Duration.class));
    }

    @Test
    void passwordLoginKeepsCurrentStatusCheckAndTokenIssueInOneTransaction() {
        String mobile = "13800000095";
        MemberUserDO user = randomUserDO(row -> row.setMobile(mobile));
        memberUserMapper.insert(user);
        when(userService.getUserByMobile(mobile)).thenReturn(user);
        when(userService.isPasswordMatch("password-fixture", user.getPassword())).thenReturn(true);
        stubTokenIssuanceRequiringTransaction();

        AppAuthLoginRespVO result = authService.login(AppAuthLoginReqVO.builder()
                .mobile(mobile).password("password-fixture").build());

        assertEquals(user.getId(), result.getUserId());
    }

    @Test
    void disabledSmsMemberCannotReceiveToken() {
        stubSyntheticAccessTokens();
        MemberUserDO smsUser = randomUserDO(row -> row.setMobile("13800000081"),
                row -> row.setStatus(CommonStatusEnum.DISABLE.getStatus()));
        memberUserMapper.insert(smsUser);
        assertThrows(ServiceException.class, () -> authService.smsLogin(AppAuthSmsLoginReqVO.builder()
                .mobile("13800000081").code("sms-fixture").from("routine").build()));
        verify(oauth2TokenApi, never()).createAccessToken(any());
    }

    @Test
    void disabledMiniSessionMemberCannotReceiveToken() throws Exception {
        stubSyntheticAccessTokens();
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(appId);
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);

        MemberUserDO miniSessionUser = randomUserDO(row -> row.setMobile("13800000082"),
                row -> row.setRoutineOpenid("disabled-mini-openid"),
                row -> row.setStatus(CommonStatusEnum.DISABLE.getStatus()));
        memberUserMapper.insert(miniSessionUser);
        WxMaJscode2SessionResult session = new WxMaJscode2SessionResult();
        session.setOpenid("disabled-mini-openid");
        session.setSessionKey("disabled-session-fixture");
        when(wxMaUserService.getSessionInfo("disabled-code-fixture")).thenReturn(session);
        when(miniRedisDAO.reserveVerifiedOpenId(appId, miniSessionUser.getId(), "disabled-mini-openid",
                Duration.ofMinutes(10))).thenReturn(true);
        AppWeixinMiniLoginVO miniRequest = new AppWeixinMiniLoginVO();
        miniRequest.setCode("disabled-code-fixture");
        assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin2(miniRequest));
        verify(oauth2TokenApi, never()).createAccessToken(any());
    }

    @Test
    void miniSessionDoesNotMaskLoginAuditWriteFailure() throws Exception {
        MemberUserDO user = randomUserDO(row -> row.setMobile("13800000981"),
                row -> row.setRoutineOpenid("audit-mini-openid"));
        memberUserMapper.insert(user);
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(WechatMiniProgramLoginConfig.FORMAL_APP_ID);
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        WxMaJscode2SessionResult session = new WxMaJscode2SessionResult();
        session.setOpenid("audit-mini-openid");
        session.setSessionKey("audit-session-key");
        when(wxMaUserService.getSessionInfo("single-use-code-fixture")).thenReturn(session);
        when(miniRedisDAO.reserveVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID, user.getId(),
                "audit-mini-openid", Duration.ofMinutes(10))).thenReturn(true);
        String auditFailureMarker = "synthetic-audit-failure-openid-marker";
        IllegalStateException auditFailure = new IllegalStateException(auditFailureMarker);
        doThrow(auditFailure).when(loginLogApi).createLoginLog(any());

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> authService.weixinMiniAppLogin2(loginRequest()));

        assertFalse(failure instanceof ServiceException);
        assertEquals("login audit write failed", failure.getMessage());
        assertFalse(containsMarker(failure, auditFailureMarker));
        verify(oauth2TokenApi, never()).createAccessToken(any());
    }

    @Test
    void disabledPhoneAuthorizationMemberCannotReceiveToken() throws Exception {
        stubSyntheticAccessTokens();
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(appId);
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        MemberUserDO phoneUser = randomUserDO(row -> row.setMobile("13800000083"),
                row -> row.setRoutineOpenid(null),
                row -> row.setStatus(CommonStatusEnum.DISABLE.getStatus()));
        memberUserMapper.insert(phoneUser);
        when(miniRedisDAO.getVerifiedSessionKey(appId, "disabled-phone-openid"))
                .thenReturn("disabled-phone-session-fixture");
        WxMaPhoneNumberInfo phone = new WxMaPhoneNumberInfo();
        phone.setPhoneNumber("13800000083");
        phone.setWatermark(new Watermark("fixture-timestamp", appId));
        when(wxMaUserService.getPhoneNoInfo("disabled-phone-session-fixture", "encrypted-fixture", "iv-fixture"))
                .thenReturn(phone);
        when(miniRedisDAO.reserveVerifiedOpenId(appId, phoneUser.getId(), "disabled-phone-openid",
                Duration.ofMinutes(10))).thenReturn(true);
        when(miniRedisDAO.bindVerifiedOpenId(eq(appId), eq(phoneUser.getId()), eq("disabled-phone-openid"), any(Duration.class)))
                .thenReturn(true);
        assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin3(
                "encrypted-fixture", "iv-fixture", "disabled-phone-openid", null));
        verify(oauth2TokenApi, never()).createAccessToken(any());
        verify(miniRedisDAO, never()).reserveVerifiedOpenId(anyString(), any(), anyString(), any(Duration.class));
    }

    @Test
    void phoneAuthorizationDoesNotMaskLoginAuditWriteFailureOrCommitProfile() throws Exception {
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        String openid = "audit-phone-openid";
        MemberUserDO user = randomUserDO(row -> row.setMobile("13800000982"),
                row -> row.setRoutineOpenid(null),
                row -> row.setNickname("before-audit"),
                row -> row.setLegacySource("legacy_h5"),
                row -> row.setLegacyMemberId("audit-legacy-member"),
                row -> row.setLegacyImportBatch("synthetic-batch"));
        memberUserMapper.insert(user);
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(appId);
        when(miniRedisDAO.getVerifiedSessionKey(appId, openid)).thenReturn("audit-phone-session-key");
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        WxMaPhoneNumberInfo phone = new WxMaPhoneNumberInfo();
        phone.setPhoneNumber(user.getMobile());
        phone.setWatermark(new Watermark("audit-watermark", appId));
        when(wxMaUserService.getPhoneNoInfo("audit-phone-session-key", "audit-encrypted", "audit-iv"))
                .thenReturn(phone);
        stubVerifiedOpenIdAttempt(user.getId(), openid, "audit-phone-attempt");
        String auditFailureMarker = "synthetic-audit-failure-mobile-marker";
        IllegalStateException auditFailure = new IllegalStateException(auditFailureMarker);
        doThrow(auditFailure).when(loginLogApi).createLoginLog(any());

        RuntimeException failure = assertThrows(RuntimeException.class,
                () -> authService.weixinMiniAppLogin3("audit-encrypted", "audit-iv", openid, null));

        assertFalse(failure instanceof ServiceException);
        assertEquals("login audit write failed", failure.getMessage());
        assertFalse(containsMarker(failure, auditFailureMarker));
        MemberUserDO after = memberUserMapper.selectById(user.getId());
        assertNull(after.getRoutineOpenid());
        assertEquals("before-audit", after.getNickname());
        assertEquals(0, claimCount());
        verify(miniRedisDAO).releaseVerifiedOpenIdAttempt(appId, user.getId(), openid, "audit-phone-attempt");
        verify(oauth2TokenApi, never()).createAccessToken(any());
    }

    @Test
    void disabledWechatMemberCannotReceiveToken() throws Exception {
        stubSyntheticAccessTokens();
        MemberUserDO wechatUser = randomUserDO(row -> row.setOpenid("disabled-wechat-openid"),
                row -> row.setStatus(CommonStatusEnum.DISABLE.getStatus()));
        memberUserMapper.insert(wechatUser);
        WxOAuth2Service officialOauth = org.mockito.Mockito.mock(WxOAuth2Service.class);
        when(mpService.getOAuth2Service()).thenReturn(officialOauth);
        when(officialOauth.getAccessToken("disabled-wechat-code")).thenReturn(
                org.mockito.Mockito.mock(WxOAuth2AccessToken.class));
        WxOAuth2UserInfo officialUser = org.mockito.Mockito.mock(WxOAuth2UserInfo.class);
        when(officialUser.getOpenid()).thenReturn("disabled-wechat-openid");
        when(officialUser.getNickname()).thenReturn("disabled-fixture");
        when(officialUser.getHeadImgUrl()).thenReturn("https://synthetic.invalid/avatar");
        when(officialOauth.getUserInfo(any(), eq(null))).thenReturn(officialUser);
        assertThrows(ServiceException.class, () -> authService.wechatAuth("disabled-wechat-code"));
        verify(oauth2TokenApi, never()).createAccessToken(any());
    }

    @Test
    void wechatAuthKeepsCurrentStatusCheckAndTokenIssueInOneTransaction() throws Exception {
        MemberUserDO user = randomUserDO(row -> row.setOpenid("wechat-enabled-openid"));
        memberUserMapper.insert(user);
        WxOAuth2Service officialOauth = org.mockito.Mockito.mock(WxOAuth2Service.class);
        when(mpService.getOAuth2Service()).thenReturn(officialOauth);
        when(officialOauth.getAccessToken("wechat-enabled-code")).thenReturn(
                org.mockito.Mockito.mock(WxOAuth2AccessToken.class));
        WxOAuth2UserInfo officialUser = org.mockito.Mockito.mock(WxOAuth2UserInfo.class);
        when(officialUser.getOpenid()).thenReturn("wechat-enabled-openid");
        when(officialOauth.getUserInfo(any(), eq(null))).thenReturn(officialUser);
        stubTokenIssuanceRequiringTransaction();

        AppAuthLoginRespVO result = authService.wechatAuth("wechat-enabled-code");

        assertEquals(user.getId(), result.getUserId());
    }

    @Test
    void wechatProfileUpdateCannotRestoreConcurrentDisableOrIssueToken() throws Exception {
        MemberUserDO created = randomUserDO(row -> row.setOpenid(null));
        when(userService.createUserIfAbsent(eq(""), any(), eq(LoginTypeEnum.WECHAT.getValue())))
                .thenAnswer(invocation -> {
                    memberUserMapper.insert(created);
                    disableMemberOutsideCurrentTransaction(created.getId());
                    return created;
                });
        WxOAuth2Service officialOauth = org.mockito.Mockito.mock(WxOAuth2Service.class);
        when(mpService.getOAuth2Service()).thenReturn(officialOauth);
        when(officialOauth.getAccessToken("wechat-race-code")).thenReturn(
                org.mockito.Mockito.mock(WxOAuth2AccessToken.class));
        WxOAuth2UserInfo officialUser = org.mockito.Mockito.mock(WxOAuth2UserInfo.class);
        when(officialUser.getOpenid()).thenReturn("wechat-race-openid");
        when(officialUser.getNickname()).thenReturn("race-profile");
        when(officialUser.getHeadImgUrl()).thenReturn("https://synthetic.invalid/race-avatar");
        when(officialOauth.getUserInfo(any(), eq(null))).thenReturn(officialUser);

        assertThrows(ServiceException.class, () -> authService.wechatAuth("wechat-race-code"));

        assertEquals(CommonStatusEnum.DISABLE.getStatus(), memberUserMapper.selectById(created.getId()).getStatus());
        verify(oauth2TokenApi, never()).createAccessToken(any());
    }

    @Test
    void disabledMemberRefreshRevokesTheNewAccessTokenAndDoesNotReturnIt() {
        MemberUserDO disabledUser = randomUserDO(row -> row.setStatus(CommonStatusEnum.DISABLE.getStatus()));
        memberUserMapper.insert(disabledUser);
        OAuth2AccessTokenRespDTO refreshed = accessToken(disabledUser.getId())
                .setAccessToken("refresh-disabled-token-fixture")
                .setUserType(UserTypeEnum.MEMBER.getValue());
        when(oauth2TokenApi.refreshAccessToken("refresh-disabled-fixture", OAuth2ClientConstants.CLIENT_ID_DEFAULT))
                .thenAnswer(invocation -> {
                    assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                    return refreshed;
                });
        when(oauth2TokenApi.removeAccessToken("refresh-disabled-token-fixture"))
                .thenAnswer(invocation -> {
                    assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
                    return refreshed;
                });

        assertThrows(ServiceException.class, () -> authService.refreshToken("refresh-disabled-fixture"));

        verify(oauth2TokenApi).removeAccessToken("refresh-disabled-token-fixture");
    }

    @Test
    void refreshStatusReadFailureRevokesMintedTokenBeforePropagating() {
        OAuth2AccessTokenRespDTO refreshed = accessToken(900001L)
                .setAccessToken("refresh-status-error-token-fixture")
                .setUserType(UserTypeEnum.MEMBER.getValue());
        when(oauth2TokenApi.refreshAccessToken("refresh-error-fixture", OAuth2ClientConstants.CLIENT_ID_DEFAULT))
                .thenReturn(refreshed);
        when(oauth2TokenApi.removeAccessToken("refresh-status-error-token-fixture")).thenReturn(refreshed);

        Object target = org.springframework.test.util.AopTestUtils.getUltimateTargetObject(authService);
        MemberUserMapper realMapper = (MemberUserMapper) org.springframework.test.util.ReflectionTestUtils
                .getField(target, "userMapper");
        MemberUserMapper failingMapper = org.mockito.Mockito.mock(MemberUserMapper.class);
        org.mockito.Mockito.doThrow(new IllegalStateException("synthetic status verification failure"))
                .when(failingMapper).selectOne(org.mockito.ArgumentMatchers.<Wrapper<MemberUserDO>>any());
        org.springframework.test.util.ReflectionTestUtils.setField(target, "userMapper", failingMapper);
        try {
            assertThrows(IllegalStateException.class, () -> authService.refreshToken("refresh-error-fixture"));
        } finally {
            org.springframework.test.util.ReflectionTestUtils.setField(target, "userMapper", realMapper);
        }

        verify(oauth2TokenApi).removeAccessToken("refresh-status-error-token-fixture");
    }

    @Test
    void legacyMiniProgramLoginIsDisabledWithoutCallingWxOrSocialClient() {
        ServiceException error = assertThrows(ServiceException.class,
                () -> authService.weixinMiniAppLogin(null));

        assertEquals(ErrorCodeConstants.LEGACY_MINI_LOGIN_DISABLED.getCode(), error.getCode());
        verify(wxMaService, never()).getUserService();
        verify(socialUserApi, never()).bindSocialUser(any());
        verify(oauth2TokenApi, never()).createAccessToken(any());
    }

    @Test
    void formalCode2SessionStoresOnlyAppBoundSessionAndIssuesProofAfterToken() throws Exception {
        MemberUserDO user = randomUserDO(
                row -> row.setRoutineOpenid("formal-openid-fixture"),
                row -> row.setMobile("13800000091"));
        memberUserMapper.insert(user);
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(WechatMiniProgramLoginConfig.FORMAL_APP_ID);
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        WxMaJscode2SessionResult session = new WxMaJscode2SessionResult();
        session.setOpenid("formal-openid-fixture");
        session.setSessionKey("session-key-fixture");
        when(wxMaUserService.getSessionInfo("single-use-code-fixture")).thenReturn(session);
        stubTokenIssuanceRequiringTransaction();
        when(miniRedisDAO.reserveVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                user.getId(), "formal-openid-fixture", Duration.ofMinutes(10))).thenReturn(true);
        when(miniRedisDAO.bindVerifiedOpenId(eq(WechatMiniProgramLoginConfig.FORMAL_APP_ID),
                eq(user.getId()), eq("formal-openid-fixture"), any(Duration.class))).thenReturn(true);

        AppAuthLoginRespVO result = authService.weixinMiniAppLogin2(loginRequest());

        assertEquals("formal-openid-fixture", result.getOpenId());
        assertEquals(user.getId(), result.getUserId());
        assertFalse(java.util.Arrays.stream(result.getClass().getDeclaredFields())
                .anyMatch(field -> field.getName().equalsIgnoreCase("sessionkey")));
        org.mockito.InOrder order = org.mockito.Mockito.inOrder(miniRedisDAO, oauth2TokenApi);
        order.verify(miniRedisDAO).saveVerifiedSessionKey(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                "formal-openid-fixture", "session-key-fixture", Duration.ofMinutes(10));
        order.verify(miniRedisDAO).reserveVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                user.getId(), "formal-openid-fixture", Duration.ofMinutes(10));
        order.verify(oauth2TokenApi).createAccessToken(any());
        org.mockito.ArgumentCaptor<Duration> proofTtl = org.mockito.ArgumentCaptor.forClass(Duration.class);
        order.verify(miniRedisDAO).bindVerifiedOpenId(eq(WechatMiniProgramLoginConfig.FORMAL_APP_ID),
                eq(user.getId()), eq("formal-openid-fixture"), proofTtl.capture());
        org.junit.jupiter.api.Assertions.assertTrue(proofTtl.getValue().toSeconds() > 0);
        org.junit.jupiter.api.Assertions.assertTrue(proofTtl.getValue().toSeconds() <= Duration.ofHours(1).toSeconds());
    }

    @Test
    void disabledFormalLoginDoesNotCallCode2SessionOrTrustLegacyOpenId() {
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(null);

        assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin2(
                loginRequest()));

        verify(wxMaService, never()).getUserService();
        verify(miniRedisDAO, never()).get(anyString());
    }

    @Test
    void existingOpenIdOwnedByAnotherSessionCannotIssueToken() throws Exception {
        MemberUserDO user = randomUserDO(row -> row.setRoutineOpenid("formal-openid-fixture"));
        memberUserMapper.insert(user);
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(WechatMiniProgramLoginConfig.FORMAL_APP_ID);
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        WxMaJscode2SessionResult session = new WxMaJscode2SessionResult();
        session.setOpenid("formal-openid-fixture");
        session.setSessionKey("session-key-fixture");
        when(wxMaUserService.getSessionInfo("single-use-code-fixture")).thenReturn(session);
        when(miniRedisDAO.reserveVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                user.getId(), "formal-openid-fixture", Duration.ofMinutes(10))).thenReturn(false);

        assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin2(
                loginRequest()));
        verify(oauth2TokenApi, never()).createAccessToken(any());
        verify(miniRedisDAO, never()).bindVerifiedOpenId(anyString(), any(), anyString(), any(Duration.class));
    }

    @Test
    void phoneAuthorizationRequiresWatermarkAndRebindsSameWechatNewPhone() throws me.chanjar.weixin.common.error.WxErrorException {
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(WechatMiniProgramLoginConfig.FORMAL_APP_ID);
        when(miniRedisDAO.getVerifiedSessionKey(WechatMiniProgramLoginConfig.FORMAL_APP_ID, "formal-openid-fixture"))
                .thenReturn("session-key-fixture");
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        WxMaPhoneNumberInfo phone = new WxMaPhoneNumberInfo();
        phone.setPhoneNumber("13800000091");
        phone.setWatermark(new Watermark("fixture-timestamp", "wx-other-app"));
        when(wxMaUserService.getPhoneNoInfo("session-key-fixture", "encrypted-fixture", "iv-fixture"))
                .thenReturn(phone);

        assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin3(
                "encrypted-fixture", "iv-fixture", "formal-openid-fixture", null));
        verify(miniRedisDAO, never()).reserveVerifiedOpenId(anyString(), any(), anyString(), any(Duration.class));

        phone.setWatermark(new Watermark("fixture-timestamp", WechatMiniProgramLoginConfig.FORMAL_APP_ID));
        // 2026-11-19 店主口径（#030 终版）：号即账户，微信号不锁定——手机号命中的账户为准，
        // 凭证覆盖到当前微信；原持有该 openid 的账户释放凭证（数据保留，资产转移走后台人工）。
        MemberUserDO shell = randomUserDO(row -> row.setMobile("13800000091"),
                row -> row.setRoutineOpenid(null));
        memberUserMapper.insert(shell);
        MemberUserDO previousOwner = randomUserDO(row -> row.setMobile("13800000092"),
                row -> row.setRoutineOpenid("formal-openid-fixture"));
        memberUserMapper.insert(previousOwner);

        when(wxMaUserService.getNewPhoneNoInfo("phone-code-fixture")).thenReturn(phone);
        // currentOpenId==null → attempt 分支（reserve/bind/complete 三段）
        when(miniRedisDAO.reserveVerifiedOpenIdAttempt(eq(WechatMiniProgramLoginConfig.FORMAL_APP_ID),
                eq(shell.getId()), eq("formal-openid-fixture"), any(Duration.class))).thenReturn("rebind-attempt-1");
        when(miniRedisDAO.bindVerifiedOpenIdAttempt(eq(WechatMiniProgramLoginConfig.FORMAL_APP_ID),
                eq(shell.getId()), eq("formal-openid-fixture"), anyString(), any(Duration.class))).thenReturn(true);
        when(miniRedisDAO.completeVerifiedOpenIdAttempt(eq(WechatMiniProgramLoginConfig.FORMAL_APP_ID),
                eq(shell.getId()), eq("formal-openid-fixture"), anyString())).thenReturn(true);
        stubSyntheticAccessTokens();

        AppAuthLoginRespVO resp = authService.weixinMiniAppLogin3(
                "encrypted-fixture", "iv-fixture", "formal-openid-fixture", "phone-code-fixture");

        assertNotNull(resp);
        assertEquals(Boolean.FALSE, resp.getNewMember());
        assertEquals(String.valueOf(shell.getId()), String.valueOf(resp.getUserId()));
        // 手机号命中账户获得凭证（绑定）；原持有账户凭证被释放（数据不动）
        assertEquals("formal-openid-fixture", memberUserMapper.selectById(shell.getId()).getRoutineOpenid());
        assertNull(memberUserMapper.selectById(previousOwner.getId()).getRoutineOpenid());
        assertEquals("13800000091", memberUserMapper.selectById(shell.getId()).getMobile());
        assertEquals("13800000092", memberUserMapper.selectById(previousOwner.getId()).getMobile());
    }

    @Test
    void phoneMatchedMemberWithLegacyClaimKeepsBindingProtectionAndOtherOpenidShellIsCovered() throws me.chanjar.weixin.common.error.WxErrorException {
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(WechatMiniProgramLoginConfig.FORMAL_APP_ID);
        when(miniRedisDAO.getVerifiedSessionKey(WechatMiniProgramLoginConfig.FORMAL_APP_ID, "formal-openid-fixture"))
                .thenReturn("session-key-fixture");
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        WxMaPhoneNumberInfo phone = new WxMaPhoneNumberInfo();
        phone.setPhoneNumber("13800000091");
        phone.setWatermark(new Watermark("fixture-timestamp", WechatMiniProgramLoginConfig.FORMAL_APP_ID));
        when(wxMaUserService.getPhoneNoInfo("session-key-fixture", "encrypted-fixture", "iv-fixture"))
                .thenReturn(phone);

        // legacy 迁移身份的绑定受 claim 保护：不同微信凭证不覆盖
        MemberUserDO legacyBound = randomUserDO(row -> row.setMobile("13800000091"),
                row -> row.setRoutineOpenid("legacy-test-openid"), row -> row.setLegacySource("h5"),
                row -> row.setLegacyMemberId("971"));
        memberUserMapper.insert(legacyBound);
        assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin3(
                "encrypted-fixture", "iv-fixture", "formal-openid-fixture", null));
        assertEquals("legacy-test-openid", memberUserMapper.selectById(legacyBound.getId()).getRoutineOpenid());
        verify(oauth2TokenApi, never()).createAccessToken(any());

        // 号即账户：普通账户（曾绑其他微信）按手机号登录 → 凭证覆盖为当前微信
        when(miniRedisDAO.reserveVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID, legacyBound.getId(),
                "formal-openid-fixture", Duration.ofMinutes(10))).thenReturn(true);
        stubSyntheticAccessTokens();
        MemberUserDO plainWithOtherOpenid = randomUserDO(row -> row.setMobile("13800000093"),
                row -> row.setRoutineOpenid("openid-B"));
        memberUserMapper.insert(plainWithOtherOpenid);
        WxMaPhoneNumberInfo phoneB = new WxMaPhoneNumberInfo();
        phoneB.setPhoneNumber("13800000093");
        phoneB.setWatermark(new Watermark("fixture-timestamp", WechatMiniProgramLoginConfig.FORMAL_APP_ID));
        when(wxMaUserService.getNewPhoneNoInfo("phone-code-b")).thenReturn(phoneB);
        when(miniRedisDAO.reserveVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID, plainWithOtherOpenid.getId(),
                "formal-openid-fixture", Duration.ofMinutes(10))).thenReturn(true);
        when(miniRedisDAO.bindVerifiedOpenId(any(), any(), any(), any())).thenReturn(true);

        AppAuthLoginRespVO resp = authService.weixinMiniAppLogin3(
                "encrypted-fixture", "iv-fixture", "formal-openid-fixture", "phone-code-b");
        assertNotNull(resp);
        assertEquals(String.valueOf(plainWithOtherOpenid.getId()), String.valueOf(resp.getUserId()));
        assertEquals("formal-openid-fixture", memberUserMapper.selectById(plainWithOtherOpenid.getId()).getRoutineOpenid());
    }

    @Test
    void phoneAuthorizationCoversExistingOrdinaryBindingWhenPhoneVerified() {
        MemberUserDO user = randomUserDO(row -> row.setMobile("13800000091"),
                row -> row.setRoutineOpenid("legacy-test-openid"));
        memberUserMapper.insert(user);
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(WechatMiniProgramLoginConfig.FORMAL_APP_ID);
        when(miniRedisDAO.getVerifiedSessionKey(WechatMiniProgramLoginConfig.FORMAL_APP_ID, "formal-openid-fixture"))
                .thenReturn("session-key-fixture");
        stubVerifiedOpenIdAttempt(user.getId(), "formal-openid-fixture", "legacy-claim-attempt");
        when(miniRedisDAO.reserveVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID, user.getId(),
                "formal-openid-fixture", Duration.ofMinutes(10))).thenReturn(true);
        when(miniRedisDAO.bindVerifiedOpenId(eq(WechatMiniProgramLoginConfig.FORMAL_APP_ID), eq(user.getId()),
                eq("formal-openid-fixture"), any(Duration.class))).thenReturn(true);
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        WxMaPhoneNumberInfo phone = new WxMaPhoneNumberInfo();
        phone.setPhoneNumber("13800000091");
        phone.setWatermark(new Watermark("fixture-timestamp", WechatMiniProgramLoginConfig.FORMAL_APP_ID));
        when(wxMaUserService.getPhoneNoInfo("session-key-fixture", "encrypted-fixture", "iv-fixture"))
                .thenReturn(phone);
        // B 语义（2026-11-19 店主口径）：普通账户手机号已验证 → 凭证覆盖到当前微信；仅 legacy 迁移身份保留拒绝。
        when(miniRedisDAO.reserveVerifiedOpenId(WechatMiniProgramLoginConfig.FORMAL_APP_ID, user.getId(),
                "formal-openid-fixture", Duration.ofMinutes(10))).thenReturn(true);
        when(miniRedisDAO.bindVerifiedOpenId(any(), any(), any(), any())).thenReturn(true);
        stubSyntheticAccessTokens();
        AppAuthLoginRespVO resp = authService.weixinMiniAppLogin3(
                "encrypted-fixture", "iv-fixture", "formal-openid-fixture", null);

        assertEquals("formal-openid-fixture", memberUserMapper.selectById(user.getId()).getRoutineOpenid());
        verify(oauth2TokenApi).createAccessToken(any());
    }

    @Test
    void explicitLegacyPhoneClaimIsIdempotentAndPreservesAssetsAndOfficialOpenId() {
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        String mobile = "13800000971";
        String openid = "verified-legacy-openid";
        MemberUserDO user = randomUserDO(row -> row.setMobile(mobile),
                row -> row.setLoginType("h5"),
                row -> row.setLegacySource("legacy_h5"),
                row -> row.setLegacyMemberId("legacy-member-971"),
                row -> row.setLegacyImportBatch("synthetic-import-1"),
                row -> row.setRoutineOpenid(null),
                row -> row.setOpenid("official-openid-971"),
                row -> row.setNowMoney(new BigDecimal("124.50")),
                row -> row.setIntegral(new BigDecimal("37")),
                row -> row.setNickname("legacy nickname"));
        memberUserMapper.insert(user);
        stubPhoneSession(mobile, openid, "legacy-session", "legacy-encrypted", "legacy-iv");
        stubVerifiedOpenIdAttempt(user.getId(), openid, "legacy-claim-attempt");
        when(miniRedisDAO.reserveVerifiedOpenId(appId, user.getId(), openid, Duration.ofMinutes(10)))
                .thenReturn(true);
        when(miniRedisDAO.bindVerifiedOpenId(eq(appId), eq(user.getId()), eq(openid), any(Duration.class)))
                .thenReturn(true);
        stubTokenIssuanceRequiringTransaction();

        AppAuthLoginRespVO first = authService.weixinMiniAppLogin3("legacy-encrypted", "legacy-iv", openid, null);
        memberUserMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<MemberUserDO>()
                .set(MemberUserDO::getLegacyImportBatch, "synthetic-import-2")
                .eq(MemberUserDO::getId, user.getId()));
        AppAuthLoginRespVO retry = authService.weixinMiniAppLogin3("legacy-encrypted", "legacy-iv", openid, null);

        MemberUserDO after = memberUserMapper.selectById(user.getId());
        assertEquals(user.getId(), first.getUserId());
        assertEquals(user.getId(), retry.getUserId());
        assertEquals(openid, after.getRoutineOpenid());
        assertEquals("official-openid-971", after.getOpenid());
        assertEquals(new BigDecimal("124.50"), after.getNowMoney());
        assertEquals(new BigDecimal("37.00"), after.getIntegral());
        assertNull(after.getLegacySource());
        assertNull(after.getLegacyMemberId());
        assertNull(after.getLegacyImportBatch());
        assertEquals(1, memberUserMapper.updateById(after));
        assertEquals("legacy_h5", jdbcTemplate.queryForObject(
                "SELECT legacy_source FROM yshop_user WHERE id = ?", String.class, user.getId()));
        assertEquals("legacy-member-971", jdbcTemplate.queryForObject(
                "SELECT legacy_member_id FROM yshop_user WHERE id = ?", String.class, user.getId()));
        assertEquals("synthetic-import-2", jdbcTemplate.queryForObject(
                "SELECT legacy_import_batch FROM yshop_user WHERE id = ?", String.class, user.getId()));
        assertEquals(1, claimCount());
        assertEquals("synthetic-import-1", jdbcTemplate.queryForObject(
                "SELECT legacy_import_batch FROM yshop_member_legacy_claim WHERE member_user_id = ?",
                String.class, user.getId()));
        assertEquals(0L, jdbcTemplate.queryForObject(
                "SELECT tenant_id FROM yshop_member_legacy_claim WHERE member_user_id = ?",
                Long.class, user.getId()));
        assertTrue(Arrays.stream(MemberLegacyClaimDO.class.getDeclaredFields())
                .map(java.lang.reflect.Field::getName)
                .noneMatch(name -> Set.of("mobile", "phone", "openid", "sessionKey", "accessToken",
                        "refreshToken").contains(name)));
        verify(miniRedisDAO, org.mockito.Mockito.times(2)).deleteVerifiedSessionKey(appId, openid);
        verify(miniRedisDAO).completeVerifiedOpenIdAttempt(appId, user.getId(), openid, "legacy-claim-attempt");
    }

    @Test
    void sameLegacySourceIdInAnotherBatchCannotBeClaimedByAnotherUid() {
        String mobile1 = "13800000984";
        String mobile2 = "13800000985";
        String openid1 = "cross-batch-openid-1";
        String openid2 = "cross-batch-openid-2";
        MemberUserDO firstUser = randomUserDO(row -> row.setMobile(mobile1),
                row -> row.setLegacySource("legacy_h5"),
                row -> row.setLegacyMemberId("stable-source-member-id"),
                row -> row.setLegacyImportBatch("synthetic-import-old"),
                row -> row.setRoutineOpenid(null));
        MemberUserDO secondUser = randomUserDO(row -> row.setMobile(mobile2),
                row -> row.setLegacySource("legacy_h5"),
                row -> row.setLegacyMemberId("stable-source-member-id"),
                row -> row.setLegacyImportBatch("synthetic-import-new"),
                row -> row.setRoutineOpenid(null));
        memberUserMapper.insert(firstUser);
        stubPhoneSession(mobile1, openid1, "cross-batch-session-1", "cross-batch-encrypted-1", "cross-batch-iv-1");
        stubVerifiedOpenIdAttempt(firstUser.getId(), openid1, "cross-batch-attempt-1");
        stubTokenIssuanceRequiringTransaction();

        authService.weixinMiniAppLogin3("cross-batch-encrypted-1", "cross-batch-iv-1", openid1, null);
        memberUserMapper.insert(secondUser);
        stubPhoneSession(mobile2, openid2, "cross-batch-session-2", "cross-batch-encrypted-2", "cross-batch-iv-2");

        assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin3(
                "cross-batch-encrypted-2", "cross-batch-iv-2", openid2, null));

        assertEquals(openid1, memberUserMapper.selectById(firstUser.getId()).getRoutineOpenid());
        assertNull(memberUserMapper.selectById(secondUser.getId()).getRoutineOpenid());
        assertEquals(1, claimCount());
        verify(oauth2TokenApi, org.mockito.Mockito.times(1)).createAccessToken(any());
    }

    @Test
    void ordinaryH5LoginTypeWithoutLegacyMetadataUsesNormalBindingWithoutClaimAudit() {
        String mobile = "13800000972";
        String openid = "ordinary-h5-openid";
        MemberUserDO user = randomUserDO(row -> row.setMobile(mobile),
                row -> row.setLoginType("h5"),
                row -> row.setRoutineOpenid(null));
        memberUserMapper.insert(user);
        stubPhoneSession(mobile, openid, "ordinary-session", "ordinary-encrypted", "ordinary-iv");
        stubVerifiedOpenIdAttempt(user.getId(), openid, "ordinary-attempt");
        stubTokenIssuanceRequiringTransaction();

        AppAuthLoginRespVO result = authService.weixinMiniAppLogin3("ordinary-encrypted", "ordinary-iv", openid, null);

        assertEquals(user.getId(), result.getUserId());
        assertEquals(openid, memberUserMapper.selectById(user.getId()).getRoutineOpenid());
        assertEquals(0, claimCount());
        // #020：老会员登录不得标记 newMember（前端必须不弹资料引导）
        assertEquals(Boolean.FALSE, result.getNewMember());
        verify(userService, never()).createUserIfAbsent(anyString(), any(), anyString());
    }

    @Test
    void newVerifiedPhoneUserUsesExistingCreatePathWithoutLegacyMetadata() {
        String mobile = "13800000973";
        String openid = "new-phone-openid";
        MemberUserDO created = randomUserDO(row -> row.setMobile(mobile),
                row -> row.setLoginType("routine"),
                row -> row.setLegacySource(null),
                row -> row.setLegacyMemberId(null),
                row -> row.setLegacyImportBatch(null),
                row -> row.setRoutineOpenid(null));
        when(userService.createUserIfAbsent(eq(mobile), any(), eq("routine"))).thenAnswer(invocation -> {
            memberUserMapper.insert(created);
            return created;
        });
        stubPhoneSession(mobile, openid, "new-session", "new-encrypted", "new-iv");
        stubVerifiedOpenIdAttempt(created.getId(), openid, "new-user-attempt");
        stubTokenIssuanceRequiringTransaction();

        AppAuthLoginRespVO result = authService.weixinMiniAppLogin3("new-encrypted", "new-iv", openid, null);

        assertEquals(created.getId(), result.getUserId());
        assertEquals(openid, memberUserMapper.selectById(created.getId()).getRoutineOpenid());
        assertEquals(0, claimCount());
        // #020：新客首登必须标记 newMember=true，前端据此只弹一次资料引导
        assertEquals(Boolean.TRUE, result.getNewMember());
        verify(userService).createUserIfAbsent(eq(mobile), any(), eq("routine"));
    }

    @Test
    void failedNewUserLoginReleasesAttemptSoNewUidCanRetryImmediately() {
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        String mobile = "13800000983";
        String openid = "new-user-retry-openid";
        AtomicInteger createdCount = new AtomicInteger();
        MemberUserDO firstUser = randomUserDO(row -> row.setId(901983L), row -> row.setMobile(mobile),
                row -> row.setRoutineOpenid(null));
        MemberUserDO retryUser = randomUserDO(row -> row.setId(901984L), row -> row.setMobile(mobile),
                row -> row.setRoutineOpenid(null));
        when(userService.createUserIfAbsent(eq(mobile), any(), eq("routine"))).thenAnswer(invocation -> {
            MemberUserDO created = createdCount.incrementAndGet() == 1 ? firstUser : retryUser;
            memberUserMapper.insert(created);
            return created;
        });
        stubPhoneSession(mobile, openid, "retry-session", "retry-encrypted", "retry-iv");
        AtomicInteger attemptCount = new AtomicInteger();
        when(miniRedisDAO.reserveVerifiedOpenIdAttempt(eq(appId), any(), eq(openid), eq(Duration.ofMinutes(10))))
                .thenAnswer(invocation -> "new-user-attempt-" + attemptCount.incrementAndGet());
        when(miniRedisDAO.bindVerifiedOpenIdAttempt(eq(appId), any(), eq(openid), anyString(), any(Duration.class)))
                .thenReturn(true);
        when(miniRedisDAO.releaseVerifiedOpenIdAttempt(eq(appId), any(), eq(openid), anyString()))
                .thenReturn(true);
        when(miniRedisDAO.completeVerifiedOpenIdAttempt(eq(appId), any(), eq(openid), anyString()))
                .thenReturn(true);
        String tokenFailureMarker = "synthetic-new-user-token-failure-marker";
        AtomicInteger tokenCalls = new AtomicInteger();
        when(oauth2TokenApi.createAccessToken(any())).thenAnswer(invocation -> {
            if (tokenCalls.incrementAndGet() == 1) throw new IllegalStateException(tokenFailureMarker);
            return accessToken(((OAuth2AccessTokenCreateReqDTO) invocation.getArgument(0)).getUserId());
        });

        ServiceException failedAttempt = assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin3(
                "retry-encrypted", "retry-iv", openid, null));
        assertFalse(containsMarker(failedAttempt, tokenFailureMarker));
        assertNull(memberUserMapper.selectByMobile(mobile), "new account creation rolls back with the failed claim");

        AppAuthLoginRespVO retry = authService.weixinMiniAppLogin3("retry-encrypted", "retry-iv", openid, null);

        assertEquals(retryUser.getId(), retry.getUserId());
        assertEquals(openid, memberUserMapper.selectById(retryUser.getId()).getRoutineOpenid());
        assertEquals(2, attemptCount.get());
        verify(miniRedisDAO).releaseVerifiedOpenIdAttempt(appId, firstUser.getId(), openid, "new-user-attempt-1");
        verify(miniRedisDAO).completeVerifiedOpenIdAttempt(appId, retryUser.getId(), openid, "new-user-attempt-2");
        assertEquals(0, claimCount());
    }

    @Test
    void claimAuditInsertFailureRollsBackBindingAndDoesNotIssueToken() {
        String mobile = "13800000974";
        String openid = "audit-failure-openid";
        MemberUserDO user = legacyUser(mobile, "audit-failure-member");
        memberUserMapper.insert(user);
        stubPhoneSession(mobile, openid, "audit-failure-session", "audit-failure-encrypted", "audit-failure-iv");
        stubVerifiedOpenIdAttempt(user.getId(), openid, "audit-failure-attempt");
        String constraint = "reject_legacy_claim_audit";
        jdbcTemplate.execute("ALTER TABLE yshop_member_legacy_claim ADD CONSTRAINT " + constraint
                + " CHECK (legacy_source <> 'legacy_h5')");
        try {
            assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin3(
                    "audit-failure-encrypted", "audit-failure-iv", openid, null));
            assertNull(memberUserMapper.selectById(user.getId()).getRoutineOpenid());
            assertEquals(0, claimCount());
            verify(oauth2TokenApi, never()).createAccessToken(any());
            verify(miniRedisDAO, never()).deleteVerifiedSessionKey(anyString(), anyString());
            verify(miniRedisDAO).releaseVerifiedOpenIdAttempt(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                    user.getId(), openid, "audit-failure-attempt");
        } finally {
            jdbcTemplate.execute("ALTER TABLE yshop_member_legacy_claim DROP CONSTRAINT " + constraint);
        }
    }

    @Test
    void tokenFailureRollsBackLegacyClaimAndKeepsVerifiedSessionForRetry() {
        String mobile = "13800000975";
        String openid = "token-failure-openid";
        MemberUserDO user = legacyUser(mobile, "token-failure-member");
        memberUserMapper.insert(user);
        stubPhoneSession(mobile, openid, "token-failure-session", "token-failure-encrypted", "token-failure-iv");
        stubVerifiedOpenIdAttempt(user.getId(), openid, "token-failure-attempt");
        String tokenFailureMarker = "synthetic-token-failure-session-marker";
        when(oauth2TokenApi.createAccessToken(any())).thenThrow(new IllegalStateException(tokenFailureMarker));

        ServiceException failure = assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin3(
                "token-failure-encrypted", "token-failure-iv", openid, null));

        assertFalse(containsMarker(failure, tokenFailureMarker));
        assertNull(memberUserMapper.selectById(user.getId()).getRoutineOpenid());
        assertEquals(0, claimCount());
        verify(miniRedisDAO, never()).deleteVerifiedSessionKey(anyString(), anyString());
        verify(miniRedisDAO).releaseVerifiedOpenIdAttempt(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                user.getId(), openid, "token-failure-attempt");
        verify(oauth2TokenApi, never()).removeAccessToken(anyString());
    }

    @Test
    void redisIdentityProofFailureRollsBackClaimAndRevokesIssuedToken() {
        String mobile = "13800000976";
        String openid = "proof-failure-openid";
        MemberUserDO user = legacyUser(mobile, "proof-failure-member");
        memberUserMapper.insert(user);
        stubPhoneSession(mobile, openid, "proof-failure-session", "proof-failure-encrypted", "proof-failure-iv");
        when(miniRedisDAO.reserveVerifiedOpenIdAttempt(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                user.getId(), openid, Duration.ofMinutes(10))).thenReturn("proof-failure-attempt");
        when(miniRedisDAO.bindVerifiedOpenIdAttempt(eq(WechatMiniProgramLoginConfig.FORMAL_APP_ID),
                eq(user.getId()), eq(openid), eq("proof-failure-attempt"), any(Duration.class))).thenReturn(false);
        when(miniRedisDAO.releaseVerifiedOpenIdAttempt(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                user.getId(), openid, "proof-failure-attempt")).thenReturn(true);
        String revokeFailureMarker = "synthetic-token-revoke-session-marker";
        when(oauth2TokenApi.removeAccessToken("unit-token")).thenAnswer(invocation -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive());
            assertNull(memberUserMapper.selectById(user.getId()).getRoutineOpenid());
            assertEquals(0, claimCount());
            throw new IllegalStateException(revokeFailureMarker);
        });
        stubTokenIssuanceRequiringTransaction();

        ServiceException failure = assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin3(
                "proof-failure-encrypted", "proof-failure-iv", openid, null));

        assertFalse(containsMarker(failure, revokeFailureMarker));
        assertNull(memberUserMapper.selectById(user.getId()).getRoutineOpenid());
        assertEquals(0, claimCount());
        verify(oauth2TokenApi).removeAccessToken("unit-token");
        verify(miniRedisDAO).releaseVerifiedOpenIdAttempt(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                user.getId(), openid, "proof-failure-attempt");
        verify(miniRedisDAO, never()).deleteVerifiedSessionKey(anyString(), anyString());
    }

    @Test
    void redisSessionCleanupFailureRollsBackClaimAndRevokesIssuedToken() {
        String mobile = "13800000977";
        String openid = "cleanup-failure-openid";
        MemberUserDO user = legacyUser(mobile, "cleanup-failure-member");
        memberUserMapper.insert(user);
        stubPhoneSession(mobile, openid, "cleanup-failure-session", "cleanup-failure-encrypted", "cleanup-failure-iv");
        stubVerifiedOpenIdAttempt(user.getId(), openid, "cleanup-failure-attempt");
        String cleanupFailureMarker = "synthetic-session-cleanup-openid-marker";
        doThrow(new IllegalStateException(cleanupFailureMarker))
                .when(miniRedisDAO).deleteVerifiedSessionKey(WechatMiniProgramLoginConfig.FORMAL_APP_ID, openid);
        when(oauth2TokenApi.removeAccessToken("unit-token")).thenThrow(
                new IllegalStateException("synthetic-token-revoke-openid-marker"));
        stubTokenIssuanceRequiringTransaction();

        ServiceException failure = assertThrows(ServiceException.class, () -> authService.weixinMiniAppLogin3(
                "cleanup-failure-encrypted", "cleanup-failure-iv", openid, null));

        assertFalse(containsMarker(failure, cleanupFailureMarker));
        assertFalse(containsMarker(failure, "synthetic-token-revoke-openid-marker"));
        assertNull(memberUserMapper.selectById(user.getId()).getRoutineOpenid());
        assertEquals(0, claimCount());
        verify(oauth2TokenApi).removeAccessToken("unit-token");
        verify(miniRedisDAO).releaseVerifiedOpenIdAttempt(WechatMiniProgramLoginConfig.FORMAL_APP_ID,
                user.getId(), openid, "cleanup-failure-attempt");
        verify(miniRedisDAO).deleteVerifiedSessionKey(WechatMiniProgramLoginConfig.FORMAL_APP_ID, openid);
    }

    @Test
    void concurrentDifferentOpenIdsForSamePhoneAllowOnlyOneBinding() throws Exception {
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        String mobile = "13800000978";
        MemberUserDO user = legacyUser(mobile, "same-phone-race-member");
        memberUserMapper.insert(user);
        stubPhoneSession(mobile, "same-phone-race-openid-a", "race-session-a", "race-encrypted-a", "race-iv-a");
        stubPhoneSession(mobile, "same-phone-race-openid-b", "race-session-b", "race-encrypted-b", "race-iv-b");
        AtomicInteger attemptCount = new AtomicInteger();
        when(miniRedisDAO.reserveVerifiedOpenIdAttempt(eq(appId), eq(user.getId()), anyString(),
                eq(Duration.ofMinutes(10)))).thenAnswer(invocation -> "same-phone-attempt-" + attemptCount.incrementAndGet());
        when(miniRedisDAO.bindVerifiedOpenIdAttempt(eq(appId), eq(user.getId()), anyString(), anyString(),
                any(Duration.class))).thenReturn(true);
        when(miniRedisDAO.completeVerifiedOpenIdAttempt(eq(appId), eq(user.getId()), anyString(), anyString()))
                .thenReturn(true);
        when(miniRedisDAO.releaseVerifiedOpenIdAttempt(eq(appId), eq(user.getId()), anyString(), anyString()))
                .thenReturn(true);
        stubTokenIssuanceRequiringTransaction();

        int successCount = runTwoPhoneLogins(
                "race-encrypted-a", "race-iv-a", "same-phone-race-openid-a",
                "race-encrypted-b", "race-iv-b", "same-phone-race-openid-b");

        assertEquals(1, successCount);
        String boundOpenId = memberUserMapper.selectById(user.getId()).getRoutineOpenid();
        assertTrue(Set.of("same-phone-race-openid-a", "same-phone-race-openid-b").contains(boundOpenId));
        assertEquals(1, claimCount());
    }

    @Test
    void concurrentDifferentPhonesCannotBindSameOpenId() throws Exception {
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        String mobileA = "13800000979";
        String mobileB = "13800000980";
        String openid = "same-openid-race";
        MemberUserDO userA = legacyUser(mobileA, "same-openid-race-member-a");
        MemberUserDO userB = legacyUser(mobileB, "same-openid-race-member-b");
        memberUserMapper.insert(userA);
        memberUserMapper.insert(userB);
        stubPhoneSession(mobileA, openid, "race-session-user-a", "race-encrypted-user-a", "race-iv-user-a");
        stubPhoneSession(mobileB, openid, "race-session-user-b", "race-encrypted-user-b", "race-iv-user-b");
        ConcurrentHashMap<String, String> activeAttempts = new ConcurrentHashMap<>();
        AtomicInteger attemptCount = new AtomicInteger();
        when(miniRedisDAO.reserveVerifiedOpenIdAttempt(eq(appId), any(), anyString(), eq(Duration.ofMinutes(10))))
                .thenAnswer(invocation -> {
                    String requestedOpenId = invocation.getArgument(2);
                    String attemptId = "same-openid-attempt-" + attemptCount.incrementAndGet();
                    return activeAttempts.putIfAbsent(requestedOpenId, attemptId) == null ? attemptId : null;
                });
        when(miniRedisDAO.bindVerifiedOpenIdAttempt(eq(appId), any(), eq(openid), anyString(), any(Duration.class)))
                .thenReturn(true);
        when(miniRedisDAO.completeVerifiedOpenIdAttempt(eq(appId), any(), eq(openid), anyString()))
                .thenAnswer(invocation -> activeAttempts.remove(openid, invocation.getArgument(3)));
        when(miniRedisDAO.releaseVerifiedOpenIdAttempt(eq(appId), any(), eq(openid), anyString()))
                .thenAnswer(invocation -> activeAttempts.remove(openid, invocation.getArgument(3)));
        stubTokenIssuanceRequiringTransaction();

        int successCount = runTwoPhoneLogins(
                "race-encrypted-user-a", "race-iv-user-a", openid,
                "race-encrypted-user-b", "race-iv-user-b", openid);

        assertEquals(1, successCount);
        assertEquals(1, jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM yshop_user WHERE routine_openid = ?", Integer.class, openid));
        assertEquals(1, claimCount());
    }

    private void stubPhoneSession(String mobile, String openid, String sessionKey, String encryptedData, String iv) {
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        when(miniProgramLoginConfig.configuredAppId()).thenReturn(appId);
        when(miniRedisDAO.getVerifiedSessionKey(appId, openid)).thenReturn(sessionKey);
        when(wxMaService.getUserService()).thenReturn(wxMaUserService);
        WxMaPhoneNumberInfo phone = new WxMaPhoneNumberInfo();
        phone.setPhoneNumber(mobile);
        phone.setWatermark(new Watermark("synthetic-watermark", appId));
        when(wxMaUserService.getPhoneNoInfo(sessionKey, encryptedData, iv)).thenReturn(phone);
    }

    private void stubVerifiedOpenIdAttempt(Long memberId, String openid, String attemptId) {
        String appId = WechatMiniProgramLoginConfig.FORMAL_APP_ID;
        when(miniRedisDAO.reserveVerifiedOpenIdAttempt(appId, memberId, openid, Duration.ofMinutes(10)))
                .thenReturn(attemptId);
        when(miniRedisDAO.bindVerifiedOpenIdAttempt(eq(appId), eq(memberId), eq(openid), eq(attemptId),
                any(Duration.class))).thenReturn(true);
        when(miniRedisDAO.completeVerifiedOpenIdAttempt(appId, memberId, openid, attemptId)).thenReturn(true);
        when(miniRedisDAO.releaseVerifiedOpenIdAttempt(appId, memberId, openid, attemptId)).thenReturn(true);
    }

    private MemberUserDO legacyUser(String mobile, String legacyMemberId) {
        return randomUserDO(row -> row.setMobile(mobile),
                row -> row.setLegacySource("legacy_h5"),
                row -> row.setLegacyMemberId(legacyMemberId),
                row -> row.setLegacyImportBatch("synthetic-legacy-batch"),
                row -> row.setRoutineOpenid(null));
    }

    private int claimCount() {
        return jdbcTemplate.queryForObject("SELECT COUNT(*) FROM yshop_member_legacy_claim", Integer.class);
    }

    private static boolean containsMarker(Throwable failure, String marker) {
        if (failure == null) return false;
        if (failure.getMessage() != null && failure.getMessage().contains(marker)) return true;
        if (containsMarker(failure.getCause(), marker)) return true;
        return Arrays.stream(failure.getSuppressed()).anyMatch(item -> containsMarker(item, marker));
    }

    private int runTwoPhoneLogins(String encryptedData1, String iv1, String openid1,
                                  String encryptedData2, String iv2, String openid2) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<Boolean> first = executor.submit(() -> runPhoneLoginAfterBarrier(
                    ready, start, encryptedData1, iv1, openid1));
            Future<Boolean> second = executor.submit(() -> runPhoneLoginAfterBarrier(
                    ready, start, encryptedData2, iv2, openid2));
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();
            return (first.get(20, TimeUnit.SECONDS) ? 1 : 0)
                    + (second.get(20, TimeUnit.SECONDS) ? 1 : 0);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private boolean runPhoneLoginAfterBarrier(CountDownLatch ready, CountDownLatch start,
                                              String encryptedData, String iv, String openid) throws Exception {
        ready.countDown();
        if (!start.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("phone login race did not start");
        try {
            authService.weixinMiniAppLogin3(encryptedData, iv, openid, null);
            return true;
        } catch (ServiceException expectedConflict) {
            return false;
        }
    }

    private OAuth2AccessTokenRespDTO accessToken(Long uid) {
        return new OAuth2AccessTokenRespDTO().setUserId(uid).setAccessToken("unit-token")
                .setRefreshToken("unit-refresh").setExpiresTime(LocalDateTime.now().plusHours(1));
    }

    private void stubSyntheticAccessTokens() {
        when(oauth2TokenApi.createAccessToken(any())).thenAnswer(invocation -> accessToken(
                ((OAuth2AccessTokenCreateReqDTO) invocation.getArgument(0)).getUserId()));
    }

    private void stubTokenIssuanceRequiringTransaction() {
        when(oauth2TokenApi.createAccessToken(any())).thenAnswer(invocation -> {
            assertTrue(TransactionSynchronizationManager.isActualTransactionActive(),
                    "current status lock and token issue must share a transaction");
            return accessToken(((OAuth2AccessTokenCreateReqDTO) invocation.getArgument(0)).getUserId());
        });
    }

    private void disableMemberOutsideCurrentTransaction(Long userId) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(true);
            try (PreparedStatement statement = connection.prepareStatement(
                    "UPDATE yshop_user SET status=? WHERE id=?")) {
                statement.setInt(1, CommonStatusEnum.DISABLE.getStatus());
                statement.setLong(2, userId);
                assertEquals(1, statement.executeUpdate());
            }
        }
    }

    private AppWeixinMiniLoginVO loginRequest() {
        AppWeixinMiniLoginVO request = new AppWeixinMiniLoginVO();
        request.setCode("single-use-code-fixture");
        return request;
    }


    // ========== 随机对象 ==========

    @SafeVarargs
    private static MemberUserDO randomUserDO(Consumer<MemberUserDO>... consumers) {
        Consumer<MemberUserDO> consumer = (o) -> {
            o.setStatus(CommonStatusEnum.ENABLE.getStatus());
            o.setTenantId(0L);
            o.setPassword(randomString());
            o.setNowMoney(BigDecimal.ZERO);
            o.setBrokeragePrice(BigDecimal.ZERO);
            o.setIntegral(BigDecimal.ZERO);
            o.setLevel(0);
            o.setIsPromoter(0);
            o.setGender(0);
            o.setLegacySource(null);
            o.setLegacyMemberId(null);
            o.setLegacyImportBatch(null);
        };
        return randomPojo(MemberUserDO.class, ArrayUtils.append(consumer, consumers));
    }


}
