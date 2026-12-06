package co.yixiang.yshop.module.order.controller.app.recharge;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.module.order.service.recharge.MemberRechargeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.Resource;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import java.util.List;
import java.util.Map;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;
import static co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;

/** #033 酒馆余额充值（会员本人；金额分运算；支付以服务端查单/回调终态为准）。 */
@Tag(name = "小程序 - 余额充值")
@RestController
@RequestMapping("/member/recharge")
@Validated
public class AppMemberRechargeController {

    @Resource
    private MemberRechargeService rechargeService;

    @Operation(summary = "充值档位")
    @GetMapping("/presets")
    public CommonResult<List<Long>> presets() {
        return success(rechargeService.presetAmounts());
    }

    @Operation(summary = "创建充值单并返回 JSAPI 支付参数")
    @PostMapping("/create")
    @co.yixiang.yshop.framework.security.core.annotations.PreAuthenticated
    public CommonResult<Map<String, Object>> create(@Valid @RequestBody RechargeCreateReqVO reqVO) {
        return success(rechargeService.create(getLoginUserId(), reqVO.getAmountFen()));
    }

    @Operation(summary = "充值单状态（含查单兜底入账）")
    @GetMapping("/status")
    @co.yixiang.yshop.framework.security.core.annotations.PreAuthenticated
    public CommonResult<Map<String, Object>> status(@RequestParam("rechargeId") Long rechargeId) {
        return success(rechargeService.status(getLoginUserId(), rechargeId));
    }

    @Data
    public static class RechargeCreateReqVO {
        /** 充值金额（分）：1–2000 元整数元 */
        @NotNull(message = "充值金额不能为空")
        @Positive(message = "充值金额必须大于 0")
        private Long amountFen;
    }
}
