package co.yixiang.yshop.module.member.service.auth;

import cn.binarywang.wx.miniapp.api.WxMaService;
import cn.binarywang.wx.miniapp.bean.WxMaJscode2SessionResult;
import cn.binarywang.wx.miniapp.bean.WxMaPhoneNumberInfo;
import cn.binarywang.wx.miniapp.bean.Watermark;
import cn.hutool.core.lang.Assert;
import cn.hutool.core.util.ObjectUtil;
import cn.hutool.core.util.StrUtil;
import co.yixiang.yshop.framework.common.enums.CommonStatusEnum;
import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.common.util.monitor.TracerUtils;
import co.yixiang.yshop.framework.common.util.servlet.ServletUtils;
import co.yixiang.yshop.module.member.controller.app.auth.vo.*;
import co.yixiang.yshop.module.member.convert.auth.AuthConvert;
import co.yixiang.yshop.module.member.convert.user.UserConvert;
import co.yixiang.yshop.module.member.dal.dataobject.legacyclaim.MemberLegacyClaimDO;
import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.dal.mysql.legacyclaim.MemberLegacyClaimMapper;
import co.yixiang.yshop.module.member.dal.mysql.user.MemberUserMapper;
import co.yixiang.yshop.module.member.dal.redis.order.MiniRedisDAO;
import co.yixiang.yshop.module.member.enums.LoginTypeEnum;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import co.yixiang.yshop.module.system.api.logger.LoginLogApi;
import co.yixiang.yshop.module.system.api.logger.dto.LoginLogCreateReqDTO;
import co.yixiang.yshop.module.system.api.oauth2.OAuth2TokenApi;
import co.yixiang.yshop.module.system.api.oauth2.dto.OAuth2AccessTokenCreateReqDTO;
import co.yixiang.yshop.module.system.api.oauth2.dto.OAuth2AccessTokenRespDTO;
import co.yixiang.yshop.module.system.api.sms.SmsCodeApi;
import co.yixiang.yshop.module.system.api.social.SocialUserApi;
import co.yixiang.yshop.module.system.api.social.dto.SocialUserBindReqDTO;
import co.yixiang.yshop.module.system.enums.logger.LoginLogTypeEnum;
import co.yixiang.yshop.module.system.enums.logger.LoginResultEnum;
import co.yixiang.yshop.module.system.enums.oauth2.OAuth2ClientConstants;
import co.yixiang.yshop.module.system.enums.sms.SmsSceneEnum;
import co.yixiang.yshop.module.system.enums.social.SocialTypeEnum;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.google.common.annotations.VisibleForTesting;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import me.chanjar.weixin.common.bean.WxOAuth2UserInfo;
import me.chanjar.weixin.common.bean.oauth2.WxOAuth2AccessToken;
import me.chanjar.weixin.common.error.WxErrorException;
import me.chanjar.weixin.mp.api.WxMpService;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Objects;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.framework.common.util.servlet.ServletUtils.getClientIP;
import static co.yixiang.yshop.module.member.enums.ErrorCodeConstants.*;

/**
 * 会员的认证 Service 接口
 *
 * @author yshop
 */
@Service
@Slf4j
public class MemberAuthServiceImpl implements MemberAuthService {

    @Resource
    private MemberUserService userService;
    @Resource
    private SmsCodeApi smsCodeApi;
    @Resource
    private LoginLogApi loginLogApi;
    @Resource
    private SocialUserApi socialUserApi;
    @Resource
    private OAuth2TokenApi oauth2TokenApi;

    @Resource
    private WxMaService wxMaService;
    @Resource
    private WxMpService mpService;

    @Resource
    private PasswordEncoder passwordEncoder;
    @Resource
    private MemberUserMapper userMapper;
    @Resource
    private MemberLegacyClaimMapper legacyClaimMapper;
    @Resource
    private MiniRedisDAO miniRedisDAO;
    @Resource
    private WechatMiniProgramLoginConfig miniProgramLoginConfig;
    @Resource
    private PlatformTransactionManager transactionManager;

    private static final Duration MINI_SESSION_TTL = Duration.ofMinutes(10);
    private static final String LEGACY_H5_SOURCE = "legacy_h5";
    private static final String MINI_PHONE_CLAIM_CHANNEL = "wechat_mini_phone";

    private static final class DisabledLoginAuditRequired extends RuntimeException {
        private final Long userId;
        private final String mobile;
        private final LoginLogTypeEnum logType;

        private DisabledLoginAuditRequired(Long userId, String mobile, LoginLogTypeEnum logType) {
            super("disabled login audit pending", null, false, false);
            this.userId = userId;
            this.mobile = mobile;
            this.logType = logType;
        }
    }

    private static final class LoginAuditWriteFailure extends RuntimeException {
        private LoginAuditWriteFailure() {
            super("login audit write failed", null, false, false);
        }
    }

    private record MiniLoginAttempt(String appId, Long memberId, String openid, String nonce) {
    }

    @Override
    public AppAuthLoginRespVO login(AppAuthLoginReqVO reqVO) {
        // 使用手机 + 密码，进行登录。
        MemberUserDO user = login0(reqVO.getMobile(), reqVO.getPassword());

        // 如果 socialType 非空，说明需要绑定社交用户
        if (reqVO.getSocialType() != null) {
            socialUserApi.bindSocialUser(new SocialUserBindReqDTO(user.getId(), getUserType().getValue(),
                    reqVO.getSocialType(), reqVO.getSocialCode(), reqVO.getSocialState()));
        }

        // 创建 Token 令牌，记录登录日志
        return createTokenAfterLoginSuccess(user, reqVO.getMobile(), LoginLogTypeEnum.LOGIN_MOBILE);
    }

    @Override
    public AppAuthLoginRespVO smsLogin(AppAuthSmsLoginReqVO reqVO) {
        try {
            // REQUIRED completes here for normal controller calls, before a disabled-login
            // audit is written. An already-active caller transaction remains the caller's
            // responsibility and cannot be released by this facade.
            return inRequiredTransaction(() -> smsLoginInTransaction(reqVO));
        } catch (DisabledLoginAuditRequired marker) {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                throw marker;
            }
            writeDisabledLoginAudit(marker);
            throw exception(AUTH_LOGIN_USER_DISABLED);
        }
    }

    private AppAuthLoginRespVO smsLoginInTransaction(AppAuthSmsLoginReqVO reqVO) {
        // 校验验证码
        String userIp = getClientIP();
        smsCodeApi.useSmsCode(AuthConvert.INSTANCE.convert(reqVO, SmsSceneEnum.MEMBER_LOGIN.getScene(), userIp));
        // SMS authentication proves control of this mobile number only. Never use a
        // client supplied OpenID to select or bind a member account.
        MemberUserDO user = userMapper.selectByMobile(reqVO.getMobile());
        if (user == null) {
            // 获得获得注册用户
            user = userService.createUserIfAbsent(reqVO.getMobile(), userIp,reqVO.getFrom());
            Assert.notNull(user, "获取用户失败，结果为空");
        }

        // 如果 socialType 非空，说明需要绑定社交用户
        if (reqVO.getSocialType() != null) {
            socialUserApi.bindSocialUser(new SocialUserBindReqDTO(user.getId(), getUserType().getValue(),
                    reqVO.getSocialType(), reqVO.getSocialCode(), reqVO.getSocialState()));
        }

        // 创建 Token 令牌，记录登录日志
        AppAuthLoginRespVO appAuthLoginRespVO = createTokenAfterLoginSuccess(user, reqVO.getMobile(),
                LoginLogTypeEnum.LOGIN_SMS);

        appAuthLoginRespVO.setUserInfo(UserConvert.INSTANCE.convert3(user));
        return appAuthLoginRespVO;
        // 创建 Token 令牌，记录登录日志
       // return createTokenAfterLoginSuccess(user, reqVO.getMobile(), LoginLogTypeEnum.LOGIN_SMS);
    }

   // @Override
//    public AppAuthLoginRespVO socialLogin(AppAuthSocialLoginReqVO reqVO) {
//        // 使用 code 授权码，进行登录。然后，获得到绑定的用户编号
//        Long userId = socialUserApi.getBindUserId(UserTypeEnum.MEMBER.getValue(), reqVO.getType(),
//                reqVO.getCode(), reqVO.getState());
//        if (userId == null) {
//            throw exception(AUTH_THIRD_LOGIN_NOT_BIND);
//        }
//
//        // 自动登录
//        MemberUserDO user = userService.getUser(userId);
//        if (user == null) {
//            throw exception(USER_NOT_EXISTS);
//        }
//
//        // 创建 Token 令牌，记录登录日志
//        return createTokenAfterLoginSuccess(user, user.getMobile(), LoginLogTypeEnum.LOGIN_SOCIAL);
//    }

    @Override
    public AppAuthLoginRespVO weixinMiniAppLogin(AppAuthWeixinMiniAppLoginReqVO reqVO) {
        // Retain the legacy endpoint for compatibility, but do not let it obtain a
        // dynamically configured WxMa/social client or issue tokens. The supported
        // login flow is auth-session + phone authorization on the fixed formal app.
        throw exception(LEGACY_MINI_LOGIN_DISABLED);
    }


    /**
     * 微信小程序的一键登录
     *
     * @param loginVO 登录信息
     * @return 登录结果
     */
    @Override
    public AppAuthLoginRespVO weixinMiniAppLogin2(AppWeixinMiniLoginVO loginVO){
        String appId = miniProgramLoginConfig.configuredAppId();
        if (appId == null || loginVO == null || StrUtil.isBlank(loginVO.getCode())) {
            throw exception(MINI_AUTH_LOGIN_BAD);
        }
        try {
            WxMaJscode2SessionResult session = wxMaService.getUserService().getSessionInfo(loginVO.getCode());
            if (session == null || StrUtil.isBlank(session.getOpenid()) || StrUtil.isBlank(session.getSessionKey())) {
                throw exception(MINI_AUTH_LOGIN_BAD);
            }
            miniRedisDAO.saveVerifiedSessionKey(appId, session.getOpenid(), session.getSessionKey(), MINI_SESSION_TTL);
            //根据openid查用户是否存在
            MemberUserDO memberUserDO = userMapper.selectOne(new LambdaQueryWrapper<MemberUserDO>()
                    .eq(MemberUserDO::getRoutineOpenid,session.getOpenid()));
            AppAuthLoginRespVO appAuthLoginRespVO = new AppAuthLoginRespVO();

            if(memberUserDO != null) {
                if (!miniRedisDAO.reserveVerifiedOpenId(appId, memberUserDO.getId(), session.getOpenid(), MINI_SESSION_TTL)) {
                    throw exception(MINI_AUTH_LOGIN_BAD);
                }
                appAuthLoginRespVO = createTokenAfterLoginSuccess(memberUserDO, memberUserDO.getMobile(),
                        LoginLogTypeEnum.LOGIN_SOCIAL);
                if (!bindVerifiedOpenId(memberUserDO.getId(), appId, session.getOpenid(), appAuthLoginRespVO)) {
                    throw exception(MINI_AUTH_LOGIN_BAD);
                }
                appAuthLoginRespVO.setUserInfo(UserConvert.INSTANCE.convert3(memberUserDO));
                //return appAuthLoginRespVO;
            }
            appAuthLoginRespVO.setOpenId(session.getOpenid());
            return appAuthLoginRespVO;

        } catch (DisabledLoginAuditRequired marker) {
            // This only escapes when an unknown outer transaction is still active.
            // Do not hide it or write an audit that the outer transaction may roll back.
            throw marker;
        } catch (LoginAuditWriteFailure auditFailure) {
            throw auditFailure;
        } catch (Exception e) {
            // 2026-11-16：禁止静默吞异常——旧实现只抛 BAD，真因（如库表/列缺失、SQL 异常）全部丢失。
            if (e instanceof ServiceException serviceFailure) {
                log.warn("[auth] legacy mini login rejected: code={}", serviceFailure.getCode());
            } else {
                log.error("[auth] legacy mini login failed unexpectedly", e);
            }
            throw exception(MINI_AUTH_LOGIN_BAD);
        }
    }


    /**
     * 微信小程序的一键登录
     *
     * @param encryptedData encryptedData
     * @param encryptedData encryptedData
     * @param encryptedData encryptedData
     * @return 登录结果
     */
    @Override
    public AppAuthLoginRespVO weixinMiniAppLogin3(String encryptedData, String iv, String openid, String phoneCode){
        AtomicReference<String> issuedAccessToken = new AtomicReference<>();
        AtomicReference<MiniLoginAttempt> attempt = new AtomicReference<>();
        try {
            AppAuthLoginRespVO response = inRequiredTransaction(() -> weixinMiniAppLogin3Verified(
                    encryptedData, iv, openid, phoneCode, issuedAccessToken, attempt));
            completeMiniLoginAttemptAfterCommit(attempt.get(), issuedAccessToken.get());
            return response;
        } catch (DisabledLoginAuditRequired marker) {
            rollbackMiniLoginAttemptAndToken(attempt.get(), issuedAccessToken.get());
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                throw marker;
            }
            writeDisabledLoginAudit(marker);
            throw exception(MINI_AUTH_LOGIN_BAD2);
        } catch (LoginAuditWriteFailure auditFailure) {
            rollbackMiniLoginAttemptAndToken(attempt.get(), issuedAccessToken.get());
            throw auditFailure;
        } catch (RuntimeException ignoredFailure) {
            rollbackMiniLoginAttemptAndToken(attempt.get(), issuedAccessToken.get());
            // 2026-11-16 #016 追加根因：此处曾静默吞掉 SQLSyntaxErrorException（候选库缺 legacy_* 列），
            // 前端只看到通用 BAD2，连续三轮无法定位。业务拒绝只记 code，未知异常必须带栈落日志。
            if (ignoredFailure instanceof ServiceException serviceFailure) {
                log.warn("[auth] mini login rejected: code={}", serviceFailure.getCode());
            } else {
                log.error("[auth] mini login failed unexpectedly", ignoredFailure);
            }
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }
    }

    private AppAuthLoginRespVO weixinMiniAppLogin3Verified(String encryptedData, String iv, String openid,
                                                            String phoneCode,
                                                            AtomicReference<String> issuedAccessToken,
                                                            AtomicReference<MiniLoginAttempt> attempt) {
        String appId = miniProgramLoginConfig.configuredAppId();
        boolean codeMode = StrUtil.isNotBlank(phoneCode);
        // 双通道入口校验：新方案 phoneCode（getphonenumber 回调 code）或旧方案 encryptedData+iv 二者必有其一；
        // openid 必须已通过 auth-session 建立已验证会话，防伪造。
        if (appId == null || StrUtil.isBlank(openid)
                || (!codeMode && (StrUtil.isBlank(encryptedData) || StrUtil.isBlank(iv)))) {
            log.warn("[auth] mini login rejected at entry: appIdConfigured={}, hasOpenid={}, hasPhoneCode={}, hasEncryptedData={}",
                    appId != null, StrUtil.isNotBlank(openid), codeMode, StrUtil.isNotBlank(encryptedData));
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }
        String sessionKey = miniRedisDAO.getVerifiedSessionKey(appId, openid);
        if (StrUtil.isBlank(sessionKey)) {
            // #016 打点：verified session 缺失=auth-session 未先建立或 TTL(10min) 过期
            log.warn("[auth] mini login rejected: no verified session for openid-prefix={}",
                    openidPrefix(openid));
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }

        final WxMaPhoneNumberInfo phoneNoInfo;
        if (codeMode) {
            // 2026-11-14 真机批次2：新版微信 getphonenumber 只回调 code（encryptedData/iv 已停止下发），
            // 服务端经 getuserphonenumber 换号；调用为服务器到服务器、access_token 已绑定正式 appid，
            // 无需旧解密路径的 watermark 校验。code 5 分钟一次性，失败即拒绝。
            // 2026-11-15 #016 打点：微信侧错误码必须落日志（GOAL v3 逐段诊断要求），不得吞掉。
            try {
                phoneNoInfo = wxMaService.getUserService().getNewPhoneNoInfo(phoneCode);
            } catch (WxErrorException wxError) {
                log.warn("[auth] phone-code exchange failed: errCode={}, errMsg={}",
                        wxError.getError() == null ? -1 : wxError.getError().getErrorCode(),
                        wxError.getError() == null ? String.valueOf(wxError.getMessage()) : wxError.getError().getErrorMsg());
                throw exception(MINI_AUTH_LOGIN_BAD2);
            } catch (Exception e) {
                log.warn("[auth] phone-code exchange failed unexpectedly: {}", e.getClass().getSimpleName());
                throw exception(MINI_AUTH_LOGIN_BAD2);
            }
            if (phoneNoInfo == null || StrUtil.isBlank(phoneNoInfo.getPhoneNumber())) {
                log.warn("[auth] phone-code exchange returned empty phone number");
                throw exception(MINI_AUTH_LOGIN_BAD2);
            }
        } else {
            try {
                phoneNoInfo = wxMaService.getUserService().getPhoneNoInfo(sessionKey, encryptedData, iv);
            } catch (Exception e) {
                log.warn("[auth] encrypted-phone decrypt failed: {}", e.getClass().getSimpleName());
                throw exception(MINI_AUTH_LOGIN_BAD2);
            }
            // WxJava 4.6.0's getPhoneNoInfo decrypts JSON but does not verify watermark.appid.
            Watermark watermark = phoneNoInfo == null ? null : phoneNoInfo.getWatermark();
            if (phoneNoInfo == null || StrUtil.isBlank(phoneNoInfo.getPhoneNumber())
                    || watermark == null || !WechatMiniProgramLoginConfig.FORMAL_APP_ID.equals(watermark.getAppid())) {
                log.warn("[auth] encrypted-phone watermark/appid validation failed");
                throw exception(MINI_AUTH_LOGIN_BAD2);
            }
        }

        String verifiedMobile = phoneNoInfo.getPhoneNumber();
        MemberUserDO memberUserDO = userMapper.selectByMobileForUpdate(verifiedMobile);
        // #020：记录本次是否为新客自动注册（用于前端仅在新客首登时弹一次资料引导）
        boolean newMember = memberUserDO == null;
        if (memberUserDO == null) {
            memberUserDO = userService.createUserIfAbsent(phoneNoInfo.getPhoneNumber(), getClientIP(),
                    LoginTypeEnum.ROUNTINE.getValue());
            if (memberUserDO != null && memberUserDO.getId() != null) {
                memberUserDO = userMapper.selectByIdForUpdate(memberUserDO.getId());
            }
        }
        if (memberUserDO == null || memberUserDO.getId() == null) {
            log.warn("[auth] mini login rejected: member create/lookup failed for verified phone");
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }
        if (!Objects.equals(verifiedMobile, memberUserDO.getMobile())) {
            log.warn("[auth] mini login rejected: mobile mismatch after member load, memberId={}", memberUserDO.getId());
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }
        if (ObjectUtil.notEqual(memberUserDO.getStatus(), CommonStatusEnum.ENABLE.getStatus())) {
            throw new DisabledLoginAuditRequired(memberUserDO.getId(), verifiedMobile,
                    LoginLogTypeEnum.LOGIN_SOCIAL);
        }

        boolean legacyH5 = isExplicitLegacyH5Member(memberUserDO);
        MemberLegacyClaimDO existingClaim = legacyClaimMapper.selectByMemberUserIdForUpdate(memberUserDO.getId());
        if (existingClaim != null && (!legacyH5 || !claimMatchesMember(existingClaim, memberUserDO))) {
            log.warn("[auth] mini login rejected: legacy claim mismatch, memberId={}", memberUserDO.getId());
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }
        if (legacyH5 && existingClaim != null
                && !Objects.equals(memberUserDO.getRoutineOpenid(), openid)) {
            log.warn("[auth] mini login rejected: legacy claim bound to another openid, memberId={}", memberUserDO.getId());
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }
        if (legacyH5 && existingClaim == null) {
            MemberLegacyClaimDO claimedLegacyIdentity = legacyClaimMapper.selectByLegacyIdentityForUpdate(
                    memberUserDO.getLegacySource(), memberUserDO.getLegacyMemberId());
            if (claimedLegacyIdentity != null
                    && !Objects.equals(claimedLegacyIdentity.getMemberUserId(), memberUserDO.getId())) {
                log.warn("[auth] mini login rejected: legacy identity already claimed by another member, memberId={}", memberUserDO.getId());
                throw exception(MINI_AUTH_LOGIN_BAD2);
            }
        }

        MemberUserDO openIdOwner = userMapper.selectByRoutineOpenidForUpdate(openid);
        if (openIdOwner != null && !Objects.equals(openIdOwner.getId(), memberUserDO.getId())) {
            // 2026-11-19 店主口径（#030 终版）：一个手机号 = 一个会员账户；微信号只是登录凭证、
            // 不与账户锁定（跟随最近一次微信验证登录）。微信已验证新号归属本微信用户 →
            // 凭证（openid）从旧账户转移到手机号命中的账户；旧账户数据保留，历史资产转移走后台人工。
            int released = userMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<MemberUserDO>()
                    .set(MemberUserDO::getRoutineOpenid, null)
                    .eq(MemberUserDO::getId, openIdOwner.getId())
                    .eq(MemberUserDO::getRoutineOpenid, openid));
            if (released != 1) {
                log.warn("[auth] openid transfer failed: release affected {} rows, oldMemberId={}",
                        released, openIdOwner.getId());
                throw exception(MINI_AUTH_LOGIN_BAD2);
            }
            log.info("[auth] openid transferred to phone-matched member: openid-prefix={}, fromMemberId={}, toMemberId={}",
                    openidPrefix(openid), openIdOwner.getId(), memberUserDO.getId());
            // #032：Redis 侧旧账户归属一并释放，否则新账户 reserve 撞 owner 冲突（23:22 实测死循环根因）。
            try {
                miniRedisDAO.releaseOpenIdOwnership(appId, openIdOwner.getId(), openid);
            } catch (RuntimeException redisCleanupFailure) {
                log.warn("[auth] openid ownership redis cleanup deferred (TTL bounds it): openid-prefix={}",
                        openidPrefix(openid));
            }
        }
        String currentOpenId = memberUserDO.getRoutineOpenid();
        boolean crossDeviceRebind = currentOpenId != null && !Objects.equals(currentOpenId, openid);
        if (crossDeviceRebind && (existingClaim != null || isExplicitLegacyH5Member(memberUserDO))) {
            // legacy 迁移身份的 openid 绑定受 claim 保护，不随换设备覆盖。
            log.warn("[auth] mini login rejected: legacy claim/openid inconsistent, memberId={}", memberUserDO.getId());
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }
        String attemptId = null;
        if (currentOpenId == null) {
            attemptId = miniRedisDAO.reserveVerifiedOpenIdAttempt(appId, memberUserDO.getId(), openid,
                    MINI_SESSION_TTL);
            if (StrUtil.isBlank(attemptId)) {
                log.warn("[auth] mini login rejected: openid attempt reservation conflict, memberId={}", memberUserDO.getId());
                throw exception(MINI_AUTH_LOGIN_BAD2);
            }
            attempt.set(new MiniLoginAttempt(appId, memberUserDO.getId(), openid, attemptId));
        } else if (!miniRedisDAO.reserveVerifiedOpenId(appId, memberUserDO.getId(), openid, MINI_SESSION_TTL)) {
            log.warn("[auth] mini login rejected: openid reservation conflict, memberId={}", memberUserDO.getId());
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }

        if (currentOpenId == null) {
            String nickname = StrUtil.isBlank(memberUserDO.getNickname())
                    ? "yshop用户_" + memberUserDO.getId() : memberUserDO.getNickname();
            if (userMapper.bindRoutineOpenidIfUnbound(memberUserDO.getId(), openid, nickname) != 1) {
                log.warn("[auth] mini login rejected: openid bind update affected 0 rows, memberId={}", memberUserDO.getId());
                throw exception(MINI_AUTH_LOGIN_BAD2);
            }
            memberUserDO.setRoutineOpenid(openid);
            memberUserDO.setNickname(nickname);
        } else if (crossDeviceRebind) {
            // 手机号即账户：换设备/换微信验证登录时，凭证覆盖到当前微信（最后验证者为准）。
            if (userMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<MemberUserDO>()
                    .set(MemberUserDO::getRoutineOpenid, openid)
                    .eq(MemberUserDO::getId, memberUserDO.getId())
                    .eq(MemberUserDO::getRoutineOpenid, currentOpenId)) != 1) {
                log.warn("[auth] mini login rejected: openid rebind update affected 0 rows, memberId={}", memberUserDO.getId());
                throw exception(MINI_AUTH_LOGIN_BAD2);
            }
            memberUserDO.setRoutineOpenid(openid);
            miniRedisDAO.deleteVerifiedSessionKey(appId, currentOpenId);
            log.info("[auth] openid rebind on phone-matched member: openid-prefix={}, memberId={}",
                    openidPrefix(openid), memberUserDO.getId());
        }

        if (legacyH5 && existingClaim == null) {
            MemberLegacyClaimDO claim = MemberLegacyClaimDO.builder()
                    .tenantId(memberUserDO.getTenantId())
                    .memberUserId(memberUserDO.getId())
                    .legacySource(memberUserDO.getLegacySource())
                    .legacyMemberId(memberUserDO.getLegacyMemberId())
                    .legacyImportBatch(memberUserDO.getLegacyImportBatch())
                    .claimChannel(MINI_PHONE_CLAIM_CHANNEL)
                    .claimedAt(LocalDateTime.now())
                    .build();
            legacyClaimMapper.insert(claim);
        }

        AppAuthLoginRespVO appAuthLoginRespVO = createTokenAfterLoginSuccess(memberUserDO, memberUserDO.getMobile(),
                LoginLogTypeEnum.LOGIN_SOCIAL);
        issuedAccessToken.set(appAuthLoginRespVO == null ? null : appAuthLoginRespVO.getAccessToken());
        boolean proofBound = attemptId == null
                ? bindVerifiedOpenId(memberUserDO.getId(), appId, openid, appAuthLoginRespVO)
                : bindVerifiedOpenIdAttempt(memberUserDO.getId(), appId, openid, appAuthLoginRespVO, attemptId);
        if (!proofBound) {
            log.warn("[auth] mini login rejected: openid proof binding failed, memberId={}", memberUserDO.getId());
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }
        miniRedisDAO.deleteVerifiedSessionKey(appId, openid);
        appAuthLoginRespVO.setOpenId(openid);
        appAuthLoginRespVO.setNewMember(newMember);
        appAuthLoginRespVO.setUserInfo(UserConvert.INSTANCE.convert3(memberUserDO));
        return appAuthLoginRespVO;
    }

    /** openid 只落前 6 位，避免日志泄露完整身份标识。 */
    private static String openidPrefix(String openid) {
        return StrUtil.isBlank(openid) || openid.length() <= 6 ? String.valueOf(openid) : openid.substring(0, 6) + "*";
    }

    private boolean isExplicitLegacyH5Member(MemberUserDO member) {
        boolean hasAnyLegacyMetadata = member.getLegacySource() != null
                || member.getLegacyMemberId() != null || member.getLegacyImportBatch() != null;
        if (!hasAnyLegacyMetadata) return false;
        if (!LEGACY_H5_SOURCE.equals(member.getLegacySource())
                || StrUtil.isBlank(member.getLegacyMemberId()) || StrUtil.isBlank(member.getLegacyImportBatch())) {
            throw exception(MINI_AUTH_LOGIN_BAD2);
        }
        return true;
    }

    private boolean claimMatchesMember(MemberLegacyClaimDO claim, MemberUserDO member) {
        // Batch records import provenance; source + source-member ID define the stable identity.
        // A same-UID, same-OpenID retry keeps the original claim batch and never inserts a second audit.
        return Objects.equals(claim.getMemberUserId(), member.getId())
                && Objects.equals(claim.getLegacySource(), member.getLegacySource())
                && Objects.equals(claim.getLegacyMemberId(), member.getLegacyMemberId());
    }

    private void completeMiniLoginAttemptAfterCommit(MiniLoginAttempt attempt, String accessToken) {
        if (attempt == null) return;
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    completeMiniLoginAttempt(attempt);
                }

                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        cleanupFailedMiniLogin(attempt, accessToken);
                    }
                }
            });
            return;
        }
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("mini-program claim cleanup requires transaction synchronization");
        }
        completeMiniLoginAttempt(attempt);
    }

    private void completeMiniLoginAttempt(MiniLoginAttempt attempt) {
        for (int retry = 0; retry < 3; retry++) {
            try {
                if (miniRedisDAO.completeVerifiedOpenIdAttempt(
                        attempt.appId(), attempt.memberId(), attempt.openid(), attempt.nonce())) return;
                return;
            } catch (RuntimeException ignoredCleanupFailure) {
                if (retry == 2) {
                    // Do not log the exception message: Redis drivers can include key arguments.
                    log.warn("Mini-program claim completion cleanup failed after retries");
                }
            }
        }
    }

    private void rollbackMiniLoginAttemptAndToken(MiniLoginAttempt attempt, String accessToken) {
        if (attempt == null && StrUtil.isBlank(accessToken)) return;
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) cleanupFailedMiniLogin(attempt, accessToken);
                }
            });
            return;
        }
        cleanupFailedMiniLogin(attempt, accessToken);
    }

    private void cleanupFailedMiniLogin(MiniLoginAttempt attempt, String accessToken) {
        if (attempt != null) {
            RuntimeException releaseFailure = null;
            for (int retry = 0; retry < 2; retry++) {
                try {
                    miniRedisDAO.releaseVerifiedOpenIdAttempt(
                            attempt.appId(), attempt.memberId(), attempt.openid(), attempt.nonce());
                    releaseFailure = null;
                    break;
                } catch (RuntimeException error) {
                    releaseFailure = error;
                }
            }
            if (releaseFailure != null) {
                // Keep cleanup failures classified without exposing driver/key details.
                log.warn("Mini-program identity reservation rollback cleanup failed after retries");
            }
        }
        if (StrUtil.isNotBlank(accessToken)) {
            try {
                inNewTransaction(() -> oauth2TokenApi.removeAccessToken(accessToken));
            } catch (RuntimeException ignoredRevokeFailure) {
                log.warn("Mini-program login token revocation failed after rollback");
            }
        }
    }

    /**
     * 微信公众号登录
     * @param code code
     * @return
     */
    @Override
    public AppAuthLoginRespVO wechatAuth(String code) {
        WxOAuth2AccessToken wxMpOAuth2AccessToken = null;
        MemberUserDO memberUserDO = null;
        try {
            wxMpOAuth2AccessToken = mpService.getOAuth2Service().getAccessToken(code);
            WxOAuth2UserInfo wxMpUser = mpService.getOAuth2Service().getUserInfo(wxMpOAuth2AccessToken, null);
            String openid = wxMpUser.getOpenid();
            //根据openid查用户是否存在
            memberUserDO = userMapper.selectOne(new LambdaQueryWrapper<MemberUserDO>()
                    .eq(MemberUserDO::getOpenid,openid));
            if (memberUserDO == null) {
                // 获得获得注册用户
                memberUserDO = userService.createUserIfAbsent("", getClientIP(),
                        LoginTypeEnum.WECHAT.getValue());
                //过滤掉表情
                String nickname = wxMpUser.getNickname();
                memberUserDO.setOpenid(openid);
                memberUserDO.setNickname(nickname);
                memberUserDO.setAvatar(wxMpUser.getHeadImgUrl());
                memberUserDO.setUsername(openid);
                LambdaUpdateWrapper<MemberUserDO> profileUpdate = new LambdaUpdateWrapper<MemberUserDO>()
                        .set(memberUserDO.getOpenid() != null, MemberUserDO::getOpenid, openid)
                        .set(memberUserDO.getNickname() != null, MemberUserDO::getNickname, memberUserDO.getNickname())
                        .set(memberUserDO.getAvatar() != null, MemberUserDO::getAvatar, memberUserDO.getAvatar())
                        .set(memberUserDO.getUsername() != null, MemberUserDO::getUsername, memberUserDO.getUsername())
                        .eq(MemberUserDO::getId, memberUserDO.getId());
                userMapper.update(null, profileUpdate);
            }
        }catch (WxErrorException e) {
            throw exception(MINI_AUTH_LOGIN_BAD);
        }

        // 创建 Token 令牌，记录登录日志
        AppAuthLoginRespVO appAuthLoginRespVO = createTokenAfterLoginSuccess(memberUserDO, memberUserDO.getNickname(),
                LoginLogTypeEnum.LOGIN_SOCIAL);
        appAuthLoginRespVO.setOpenId(memberUserDO.getOpenid());
        appAuthLoginRespVO.setUserInfo(UserConvert.INSTANCE.convert3(memberUserDO));
        return appAuthLoginRespVO;
    }

    private boolean bindVerifiedOpenId(Long memberId, String appId, String openid, AppAuthLoginRespVO login) {
        Duration ttl = verifiedOpenIdTtl(login);
        return ttl != null && miniRedisDAO.bindVerifiedOpenId(appId, memberId, openid, ttl);
    }

    private boolean bindVerifiedOpenIdAttempt(Long memberId, String appId, String openid,
                                              AppAuthLoginRespVO login, String attemptId) {
        Duration ttl = verifiedOpenIdTtl(login);
        return ttl != null && miniRedisDAO.bindVerifiedOpenIdAttempt(appId, memberId, openid, attemptId, ttl);
    }

    private Duration verifiedOpenIdTtl(AppAuthLoginRespVO login) {
        if (login == null || login.getExpiresTime() == null) return null;
        Duration ttl = Duration.between(LocalDateTime.now(), login.getExpiresTime());
        return ttl.isNegative() || ttl.isZero() ? null : ttl;
    }

    private AppAuthLoginRespVO createTokenAfterLoginSuccess(MemberUserDO user, String mobile, LoginLogTypeEnum logType) {
        try {
            return inRequiredTransaction(() -> {
                MemberUserDO currentUser = selectCurrentUserForToken(user.getId());
                if (currentUser == null
                        || ObjectUtil.notEqual(currentUser.getStatus(), CommonStatusEnum.ENABLE.getStatus())) {
                    throw new DisabledLoginAuditRequired(user.getId(), mobile, logType);
                }
                // Keep the successful audit and token issue in the same transaction as the
                // current-user lock and any surrounding SMS/mini-program login changes.
                try {
                    createLoginLog(user.getId(), mobile, logType, LoginResultEnum.SUCCESS);
                } catch (RuntimeException auditFailure) {
                    throw new LoginAuditWriteFailure();
                }
                OAuth2AccessTokenRespDTO accessTokenRespDTO = oauth2TokenApi.createAccessToken(
                        new OAuth2AccessTokenCreateReqDTO().setUserId(user.getId())
                                .setUserType(getUserType().getValue())
                                .setClientId(OAuth2ClientConstants.CLIENT_ID_DEFAULT));
                return AuthConvert.INSTANCE.convert(accessTokenRespDTO);
            });
        } catch (DisabledLoginAuditRequired marker) {
            if (TransactionSynchronizationManager.isActualTransactionActive()) {
                // SMS and mini3 own a wider REQUIRED transaction. Let that whole unit roll
                // back before their public facade records the failure audit.
                throw marker;
            }
            writeDisabledLoginAudit(marker);
            throw exception(AUTH_LOGIN_USER_DISABLED);
        }
    }

    /** #030 终版：解绑微信（无前端入口，后台/人工用）。账户与资产不动，仅清除小程序登录凭证。 */
    @Override
    public boolean unbindWechatMini(Long memberId) {
        if (memberId == null) throw exception(co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST);
        MemberUserDO user = userMapper.selectById(memberId);
        if (user == null) throw exception(USER_NOT_EXISTS);
        String bound = user.getRoutineOpenid();
        if (StrUtil.isBlank(bound)) return true; // 幂等：未绑定即成功
        if (userMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<MemberUserDO>()
                .set(MemberUserDO::getRoutineOpenid, null)
                .eq(MemberUserDO::getId, memberId)
                .eq(MemberUserDO::getRoutineOpenid, bound)) != 1) {
            throw exception(co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST);
        }
        miniRedisDAO.deleteVerifiedSessionKey(appIdConfigured(), bound);
        log.info("[auth] wechat unbind: memberId={}", memberId);
        return true;
    }

    private String appIdConfigured() {
        return miniProgramLoginConfig.configuredAppId();
    }

    private void writeDisabledLoginAudit(DisabledLoginAuditRequired marker) {
        try {
            createLoginLog(marker.userId, marker.mobile, marker.logType, LoginResultEnum.USER_DISABLED);
        } catch (RuntimeException auditFailure) {
            throw new LoginAuditWriteFailure();
        }
    }

    private MemberUserDO selectCurrentUserForToken(Long userId) {
        return userMapper.selectOne(new LambdaQueryWrapper<MemberUserDO>()
                .select(MemberUserDO::getId, MemberUserDO::getStatus)
                .eq(MemberUserDO::getId, userId)
                .last("FOR UPDATE"));
    }

//    @Override
//    public String getSocialAuthorizeUrl(Integer type, String redirectUri) {
//        return socialUserApi.getAuthorizeUrl(type, redirectUri);
//    }

    private MemberUserDO login0(String mobile, String password) {
        final LoginLogTypeEnum logTypeEnum = LoginLogTypeEnum.LOGIN_MOBILE;
        // 校验账号是否存在
        MemberUserDO user = userService.getUserByMobile(mobile);
        if (user == null) {
            createLoginLog(null, mobile, logTypeEnum, LoginResultEnum.BAD_CREDENTIALS);
            throw exception(AUTH_LOGIN_BAD_CREDENTIALS);
        }
        if (!userService.isPasswordMatch(password, user.getPassword())) {
            createLoginLog(user.getId(), mobile, logTypeEnum, LoginResultEnum.BAD_CREDENTIALS);
            throw exception(AUTH_LOGIN_BAD_CREDENTIALS);
        }
        // 校验是否禁用
        if (ObjectUtil.notEqual(user.getStatus(), CommonStatusEnum.ENABLE.getStatus())) {
            createLoginLog(user.getId(), mobile, logTypeEnum, LoginResultEnum.USER_DISABLED);
            throw exception(AUTH_LOGIN_USER_DISABLED);
        }
        return user;
    }

    private void createLoginLog(Long userId, String mobile, LoginLogTypeEnum logType, LoginResultEnum loginResult) {
        // 插入登录日志
        LoginLogCreateReqDTO reqDTO = new LoginLogCreateReqDTO();
        reqDTO.setLogType(logType.getType());
        reqDTO.setTraceId(TracerUtils.getTraceId());
        reqDTO.setUserId(userId);
        reqDTO.setUserType(getUserType().getValue());
        reqDTO.setUsername(mobile);
        reqDTO.setUserAgent(ServletUtils.getUserAgent());
        reqDTO.setUserIp(getClientIP());
        reqDTO.setResult(loginResult.getResult());
        loginLogApi.createLoginLog(reqDTO);
        // 更新最后登录时间
        if (userId != null && Objects.equals(LoginResultEnum.SUCCESS.getResult(), loginResult.getResult())) {
            userService.updateUserLogin(userId, getClientIP());
        }
    }

    @Override
    public void logout(String token) {
        // 删除访问令牌
        OAuth2AccessTokenRespDTO accessTokenRespDTO = oauth2TokenApi.removeAccessToken(token);
        if (accessTokenRespDTO == null) {
            return;
        }
        // 删除成功，则记录登出日志
        createLogoutLog(accessTokenRespDTO.getUserId());
    }

    @Override
    public void updatePassword(Long userId, AppAuthUpdatePasswordReqVO reqVO) {
        // 检验旧密码
        MemberUserDO userDO = checkOldPassword(userId, reqVO.getOldPassword());

        // 更新用户密码
        // TODO yshop：需要重构到用户模块
        userMapper.updateById(MemberUserDO.builder().id(userDO.getId())
                .password(passwordEncoder.encode(reqVO.getPassword())).build());
    }

//    @Override
//    public void resetPassword(AppAuthResetPasswordReqVO reqVO) {
//        // 检验用户是否存在
//        MemberUserDO userDO = checkUserIfExists(reqVO.getMobile());
//
//        // 使用验证码
//        smsCodeApi.useSmsCode(AuthConvert.INSTANCE.convert(reqVO, SmsSceneEnum.MEMBER_FORGET_PASSWORD,
//                getClientIP()));
//
//        // 更新密码
//        userMapper.updateById(MemberUserDO.builder().id(userDO.getId())
//                .password(passwordEncoder.encode(reqVO.getPassword())).build());
//    }

    @Override
    public void sendSmsCode(Long userId, AppAuthSmsSendReqVO reqVO) {
        // TODO 要根据不同的场景，校验是否有用户
        smsCodeApi.sendSmsCode(AuthConvert.INSTANCE.convert(reqVO).setCreateIp(getClientIP()));
    }

    @Override
    public AppAuthLoginRespVO refreshToken(String refreshToken) {
        OAuth2AccessTokenRespDTO accessTokenDO = inNewTransaction(() -> oauth2TokenApi.refreshAccessToken(
                refreshToken, OAuth2ClientConstants.CLIENT_ID_DEFAULT));
        if (accessTokenDO == null) {
            throw exception(AUTH_LOGIN_BAD_CREDENTIALS);
        }
        try {
            // Do not reserve an outer connection while refreshing in REQUIRES_NEW.
            // Keep the enabled-state lock through validation/conversion, then release
            // that transaction before any independent revocation compensation.
            return inRequiredTransaction(() -> {
            if (accessTokenDO.getUserId() == null
                    || !Objects.equals(accessTokenDO.getUserType(), getUserType().getValue())) {
                throw exception(AUTH_LOGIN_BAD_CREDENTIALS);
            }
            MemberUserDO currentUser = selectCurrentUserForToken(accessTokenDO.getUserId());
            if (currentUser == null || ObjectUtil.notEqual(currentUser.getStatus(), CommonStatusEnum.ENABLE.getStatus())) {
                throw exception(AUTH_LOGIN_USER_DISABLED);
            }
            return AuthConvert.INSTANCE.convert(accessTokenDO);
            });
        } catch (RuntimeException validationFailure) {
            if (StrUtil.isNotBlank(accessTokenDO.getAccessToken())) {
                try {
                    inNewTransaction(() -> oauth2TokenApi.removeAccessToken(accessTokenDO.getAccessToken()));
                } catch (RuntimeException revokeFailure) {
                    validationFailure.addSuppressed(revokeFailure);
                }
            }
            throw validationFailure;
        }
    }

    private <T> T inNewTransaction(java.util.function.Supplier<T> action) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction.execute(status -> action.get());
    }

    private <T> T inRequiredTransaction(java.util.function.Supplier<T> action) {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        return transaction.execute(status -> action.get());
    }

    /**
     * 校验旧密码
     *
     * @param id          用户 id
     * @param oldPassword 旧密码
     * @return MemberUserDO 用户实体
     */
    @VisibleForTesting
    public MemberUserDO checkOldPassword(Long id, String oldPassword) {
        MemberUserDO user = userMapper.selectById(id);
        if (user == null) {
            throw exception(USER_NOT_EXISTS);
        }
        // 参数：未加密密码，编码后的密码
        if (!passwordEncoder.matches(oldPassword,user.getPassword())) {
            throw exception(USER_PASSWORD_FAILED);
        }
        return user;
    }

    public MemberUserDO checkUserIfExists(String mobile) {
        MemberUserDO user = userMapper.selectByMobile(mobile);
        if (user == null) {
            throw exception(USER_NOT_EXISTS);
        }
        return user;
    }

    private void createLogoutLog(Long userId) {
        LoginLogCreateReqDTO reqDTO = new LoginLogCreateReqDTO();
        reqDTO.setLogType(LoginLogTypeEnum.LOGOUT_SELF.getType());
        reqDTO.setTraceId(TracerUtils.getTraceId());
        reqDTO.setUserId(userId);
        reqDTO.setUserType(getUserType().getValue());
        reqDTO.setUsername(getMobile(userId));
        reqDTO.setUserAgent(ServletUtils.getUserAgent());
        reqDTO.setUserIp(getClientIP());
        reqDTO.setResult(LoginResultEnum.SUCCESS.getResult());
        loginLogApi.createLoginLog(reqDTO);
    }

    private String getMobile(Long userId) {
        if (userId == null) {
            return null;
        }
        MemberUserDO user = userService.getUser(userId);
        return user != null ? user.getMobile() : null;
    }

    private UserTypeEnum getUserType() {
        return UserTypeEnum.MEMBER;
    }

}
