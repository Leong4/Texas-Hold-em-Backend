package co.yixiang.yshop.module.bar.controller.app;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.framework.security.core.annotations.PreAuthenticated;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.bar.service.BarDealerService;
import co.yixiang.yshop.module.bar.service.BarDealerSettleService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.DEALER_SETTLE_PENDING_APPROVAL;

/**
 * 工作人员工作台接口（/app-api/bar/dealer，MEMBER 会话）。
 * 鉴权链在 BarDealerService 内：MEMBER → DEALER 绑定 → bar:dealer:operate → 门店白名单 → 在岗桌位。
 */
@Tag(name = "用户 APP - 工作人员工作台")
@RestController
@RequestMapping("/bar/dealer")
@Validated
@RequiredArgsConstructor
public class AppBarDealerController {

    private final BarDealerService dealerService;
    private final BarDealerSettleService dealerSettleService;

    public record DutyClaimReqVO(@NotNull @Positive Long shopId,
                                 @NotBlank @Size(max = 256) String token) {}

    @PostMapping("/duty/claim")
    @PreAuthenticated
    @Operation(summary = "扫 R2 工作人员码上岗（同局换人原子交接并留痕）")
    public CommonResult<BarDealerService.DutyVO> dutyClaim(@RequestBody @Valid DutyClaimReqVO req) {
        return success(dealerService.dutyClaim(req.shopId(), SecurityFrameworkUtils.getLoginUserId(), req.token()));
    }

    @PostMapping("/duty/release")
    @PreAuthenticated
    @Operation(summary = "本人离岗")
    public CommonResult<Boolean> dutyRelease() {
        dealerService.dutyRelease(SecurityFrameworkUtils.getLoginUserId());
        return success(true);
    }

    @GetMapping("/duty/current")
    @PreAuthenticated
    @Operation(summary = "本人在岗信息（桌号等）；无在岗返回 null")
    public CommonResult<BarDealerService.DutyVO> dutyCurrent() {
        return success(dealerService.dutyCurrent(SecurityFrameworkUtils.getLoginUserId()));
    }

    public record RoundStartReqVO(@NotNull @Positive Long tableId,
                                  @Size(max = 50) String formatCode) {}

    @PostMapping("/round/start")
    @PreAuthenticated
    @Operation(summary = "开始游戏（本人在岗桌开局；formatCode 为空默认 ENTERTAINMENT）")
    public CommonResult<BarDealerService.RoundVO> roundStart(@RequestBody @Valid RoundStartReqVO req) {
        return success(dealerService.roundStart(SecurityFrameworkUtils.getLoginUserId(),
                req.tableId(), req.formatCode()));
    }

    @GetMapping("/round/current")
    @PreAuthenticated
    @Operation(summary = "当前局 + 局内玩家 + 桌位状态")
    public CommonResult<BarDealerService.RoundCurrentVO> roundCurrent(
            @RequestParam("tableId") @NotNull @Positive Long tableId) {
        return success(dealerService.roundCurrent(SecurityFrameworkUtils.getLoginUserId(), tableId));
    }

    @GetMapping("/formats")
    @PreAuthenticated
    @Operation(summary = "开局可选赛制列表（下拉；与开局赛制解析同口径，按 formatCode 去重排序）")
    public CommonResult<List<BarDealerService.DealerFormatVO>> formats(
            @RequestParam("shopId") @NotNull @Positive Long shopId) {
        return success(dealerService.listDealerFormats(shopId, SecurityFrameworkUtils.getLoginUserId()));
    }

    public record SeatKickReqVO(@NotNull @Positive Long tournamentId,
                                @NotNull @Positive Long userId) {}

    @PostMapping("/seat/kick")
    @PreAuthenticated
    @Operation(summary = "下位（局进行中 + 本人在岗；释放其座位）")
    public CommonResult<Boolean> seatKick(@RequestBody @Valid SeatKickReqVO req) {
        dealerService.seatKick(SecurityFrameworkUtils.getLoginUserId(), req.tournamentId(), req.userId());
        return success(true);
    }

    // ---------------- B2b 结算发奖 ----------------

    public record RankReqVO(@NotNull @Positive Long userId,
                            @NotNull Integer rank) {}

    public record RoundSettleReqVO(@NotNull @Positive Long tournamentId,
                                   @NotEmpty @Size(max = 3) @Valid List<RankReqVO> ranks) {}

    @PostMapping("/round/settle")
    @PreAuthenticated
    @Operation(summary = "本局结束并提交一二三名（工作人员本人在名次中→转店长审批，返回 1_090_000_510）")
    public CommonResult<BarDealerSettleService.SettleResultVO> settle(@RequestBody @Valid RoundSettleReqVO req) {
        List<BarDealerSettleService.RankEntry> ranks = req.ranks().stream()
                .map(r -> new BarDealerSettleService.RankEntry(r.userId(), r.rank())).toList();
        var submit = dealerSettleService.submit(SecurityFrameworkUtils.getLoginUserId(),
                req.tournamentId(), ranks);
        if (submit.pendingApproval()) {
            // 草稿已在服务事务中落库（局保持进行中），此处以明确错误码告知等待店长审批
            throw exception(DEALER_SETTLE_PENDING_APPROVAL);
        }
        return success(submit.result());
    }
}
