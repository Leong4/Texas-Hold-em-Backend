package co.yixiang.yshop.module.bar.controller.admin;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.module.bar.service.BarAccess;
import co.yixiang.yshop.module.bar.service.BarWxacodeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

/**
 * 酒馆桌位微信小程序码（批次 2）：与 /table/admission-qr 同源的 R1 token，
 * 以微信小程序码（scene 版）形式签发，供顾客微信「扫一扫」直达小程序。
 * 权限与 admission-qr 一致：bar:table:write + 门店分配。
 */
@Tag(name = "管理后台 - 酒馆桌位小程序码")
@RestController
@RequestMapping("/bar")
@Validated
@RequiredArgsConstructor
public class BarTableWxacodeController {

    private final BarAccess access;
    private final BarWxacodeService wxacodeService;

    @GetMapping("/table/admission-wxacode")
    @Operation(summary = "生成 R1 桌位微信小程序码（PNG base64；scene=s{shopId}t{tableId}n{seatNo}，seatNo=0 自动选座）")
    public CommonResult<BarWxacodeService.WxacodeVO> admissionWxacode(
            @RequestParam("shopId") Long shopId,
            @RequestParam("tableId") Long tableId,
            @RequestParam(value = "seatNo", defaultValue = "0") int seatNo) {
        access.require("bar:table:write", shopId);
        return success(wxacodeService.admissionWxacode(shopId, tableId, seatNo));
    }
}
