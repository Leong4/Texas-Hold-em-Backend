package co.yixiang.yshop.module.member.controller.app.auth.vo;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;


@Schema(description = "用户 APP - 微信小程序手机登录 VO")
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AppWxMiniLoginVO {


    @Schema(description = "旧方案登录encryptedData（新版微信 getphonenumber 已停止下发，保留兼容）", example = "word")
    private String encryptedData;

    @Schema(description = "旧方案登录iv", example = "word")
    private String iv;

    @Schema(description = "登录openid", required = true, example = "word")
    @NotEmpty(message = "登录openid不能为空")
    private String openid;

    @Schema(description = "新方案动态令牌：getphonenumber 回调 code（5 分钟一次性），与 encryptedData 二选一", example = "word")
    private String phoneCode;

}
