package co.yixiang.yshop.module.member.controller.app.auth;

import co.yixiang.yshop.framework.apilog.core.annotation.ApiAccessLog;
import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppAuthLoginRespVO;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppWeixinMiniLoginVO;
import co.yixiang.yshop.module.member.controller.app.auth.vo.AppWxMiniLoginVO;
import co.yixiang.yshop.module.member.service.auth.MemberAuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

/** Mini-program endpoints keep login payloads out of API and error logs. */
@Tag(name = "用户 APP - 微信小程序认证")
@RestController
@RequestMapping("/member/auth")
@Validated
public class AppMiniProgramAuthController {

    @Resource
    private MemberAuthService authService;

    @Value("${yshop.info.isActive}")
    private Boolean isActive;

    @PostMapping("/auth-session")
    @Operation(summary = "微信小程序登录")
    @ApiAccessLog(requestEnable = false, responseEnable = false)
    public CommonResult<AppAuthLoginRespVO> weixinMiniAppLogin2(@RequestBody @Valid AppWeixinMiniLoginVO loginVO) {
        AppAuthLoginRespVO response = authService.weixinMiniAppLogin2(loginVO);
        response.setIsActive(isActive);
        return success(response);
    }

    @PostMapping("/auth-miniapp-login")
    @Operation(summary = "微信小程序手机号登录")
    @ApiAccessLog(requestEnable = false, responseEnable = false)
    public CommonResult<AppAuthLoginRespVO> weixinMiniAppLogin3(@RequestBody @Valid AppWxMiniLoginVO loginVO) {
        return success(authService.weixinMiniAppLogin3(loginVO.getEncryptedData(), loginVO.getIv(),
                loginVO.getOpenid(), loginVO.getPhoneCode()));
    }
}
