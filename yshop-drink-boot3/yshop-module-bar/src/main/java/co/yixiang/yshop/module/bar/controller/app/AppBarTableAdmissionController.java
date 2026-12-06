package co.yixiang.yshop.module.bar.controller.app;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.framework.security.core.annotations.PreAuthenticated;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO;
import co.yixiang.yshop.module.bar.service.BarWxacodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

/**
 * 用户端酒馆桌位 token（批次 2）：微信「扫一扫」进入小程序 scan 页后，
 * 以桌编码 + 座位号换一份现签 R1 token，后续走既有 claim-with-ticket 入座。
 * 只读签发、无副作用，故不需要 requestId 幂等键。
 */
@Tag(name = "用户 APP - 酒馆桌位 token")
@RestController
@RequestMapping("/bar")
@Validated
@RequiredArgsConstructor
public class AppBarTableAdmissionController {

    public record AdmissionTokenReqVO(
            @NotBlank @Pattern(regexp = "[A-Z0-9-]{1,16}") String tableCode,
            @NotNull @Min(0) @Max(BarSeatDO.MAX_SEAT_NO) Integer seatNo,
            /** 可选；缺省时要求桌编码在全部营业门店中唯一，否则拒绝。 */
            Long shopId) {}

    private final BarWxacodeService wxacodeService;

    @PostMapping("/tables/admission-token")
    @PreAuthenticated
    @Operation(summary = "桌编码换签 R1 入座 token（扫桌位小程序码场景；shopId 可选）")
    public CommonResult<BarWxacodeService.AdmissionTokenVO> admissionToken(
            @RequestBody @Valid AdmissionTokenReqVO req) {
        return success(wxacodeService.admissionToken(req.shopId(), req.tableCode(), req.seatNo()));
    }
}
