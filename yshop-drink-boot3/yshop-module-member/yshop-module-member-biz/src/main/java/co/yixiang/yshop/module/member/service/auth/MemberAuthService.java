package co.yixiang.yshop.module.member.service.auth;

import co.yixiang.yshop.module.member.controller.app.auth.vo.*;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.RequestParam;


/**
 * 会员的认证 Service 接口
 *
 * 提供用户的账号密码登录、token 的校验等认证相关的功能
 *
 * @author yshop
 */
public interface MemberAuthService {

    /**
     * 手机 + 密码登录
     *
     * @param reqVO 登录信息
     * @return 登录结果
     */
    AppAuthLoginRespVO login(@Valid AppAuthLoginReqVO reqVO);

    /**
     * 基于 token 退出登录
     *
     * @param token token
     */
    void logout(String token);

    /**
     * 手机 + 验证码登陆
     *
     * @param reqVO 登陆信息
     * @return 登录结果
     */
    AppAuthLoginRespVO smsLogin(@Valid AppAuthSmsLoginReqVO reqVO);

    /**
     * 社交登录，使用 code 授权码
     *
     * @param reqVO 登录信息
     * @return 登录结果
     */
    //AppAuthLoginRespVO socialLogin(@Valid AppAuthSocialLoginReqVO reqVO);

    /**
     * 微信小程序的一键登录
     *
     * @param reqVO 登录信息
     * @return 登录结果
     */
    AppAuthLoginRespVO weixinMiniAppLogin(AppAuthWeixinMiniAppLoginReqVO reqVO);

    /**
     * 微信小程序的一键登录
     *
     * @param loginVO 登录信息
     * @return 登录结果
     */
    AppAuthLoginRespVO weixinMiniAppLogin2(AppWeixinMiniLoginVO loginVO);

    /**
     * 微信小程序的一键登录（手机号）
     *
     * @param encryptedData 旧方案加密数据（新版微信已停止下发，保留兼容）
     * @param iv 旧方案向量
     * @param openid 已验证会话的 openid
     * @param phoneCode 新方案动态令牌（getphonenumber 回调 code，5 分钟一次性）；与 encryptedData 二选一
     * @return 登录结果
     */
    AppAuthLoginRespVO weixinMiniAppLogin3(String encryptedData, String iv, String openid, String phoneCode);

    /**
     * 微信公众号的一键登录
     *
     * @param code code
     * @return 登录结果
     */
    AppAuthLoginRespVO wechatAuth(String code);


    /**
     * 获得社交认证 URL
     *
     * @param type 社交平台类型
     * @param redirectUri 跳转地址
     * @return 认证 URL
     */
    //String getSocialAuthorizeUrl(Integer type, String redirectUri);

    /**
     * 修改用户密码
     * @param userId 用户id
     * @param userReqVO 用户请求实体类
     */
    void updatePassword(Long userId, AppAuthUpdatePasswordReqVO userReqVO);

    /**
     * 忘记密码
     * @param userReqVO 用户请求实体类
     */
    //void resetPassword(AppAuthResetPasswordReqVO userReqVO);

    /**
     * 给用户发送短信验证码
     *
     * @param userId 用户编号
     * @param reqVO 发送信息
     */
    void sendSmsCode(Long userId, AppAuthSmsSendReqVO reqVO);

    /**
     * 刷新访问令牌
     *
     * @param refreshToken 刷新令牌
     * @return 登录结果
     */
    AppAuthLoginRespVO refreshToken(String refreshToken);


    /** #030 终版：解绑微信小程序登录凭证（账户与资产不动；幂等）。 */
    boolean unbindWechatMini(Long memberId);
}
