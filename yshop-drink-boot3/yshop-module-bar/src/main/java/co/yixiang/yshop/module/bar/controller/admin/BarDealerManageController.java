package co.yixiang.yshop.module.bar.controller.admin;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.bar.dal.dataobject.BarStaffBindingDO;
import co.yixiang.yshop.module.bar.service.BarAccess;
import co.yixiang.yshop.module.bar.service.BarDealerManageService;
import co.yixiang.yshop.module.bar.service.BarDealerSettleService;
import co.yixiang.yshop.module.bar.service.BarScoreService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

/**
 * 工作人员 B2b 管理端接口（/admin-api/bar）：
 * - 结算审批（决策#8×#9 调和：工作人员在名次中的局由店长落分，权限 bar:tournament:write）；
 * - 员工绑定管理（决策#2 录入路径，权限 bar:staffbind:write）；
 * - 赛制与奖励工作台（决策#4/#5 数据源，权限 bar:format:write）。
 * 门店归属校验统一走 BarAccess.require(permission, shopId)，默认拒绝。
 */
@Tag(name = "管理后台 - 酒馆工作人员")
@RestController
@RequestMapping("/bar")
@Validated
@RequiredArgsConstructor
public class BarDealerManageController {

    private final BarDealerSettleService settleService;
    private final BarDealerManageService manageService;
    private final BarScoreService scoreService;
    private final BarAccess access;

    // ---------------- 结算审批 ----------------

    public record SettleApproveReqVO(@NotNull @Positive Long tournamentId,
                                     @NotBlank @Size(max = 96) String revision) {}

    @PostMapping("/dealer/round/settle-approve")
    @Operation(summary = "店长审批通过结算草稿（落分+发奖，草稿随之清除）")
    public CommonResult<BarDealerSettleService.SettleResultVO> settleApprove(
            @RequestBody @Valid SettleApproveReqVO req) {
        access.require("bar:tournament:write", scoreService.getTournament(req.tournamentId()).getShopId());
        return success(settleService.approve(SecurityFrameworkUtils.getLoginUserId(),
                req.tournamentId(), req.revision()));
    }

    @PostMapping("/dealer/round/settle-reject")
    @Operation(summary = "店长驳回结算草稿（清草稿，局保持进行中）")
    public CommonResult<Boolean> settleReject(@RequestBody @Valid SettleApproveReqVO req) {
        access.require("bar:tournament:write", scoreService.getTournament(req.tournamentId()).getShopId());
        settleService.reject(SecurityFrameworkUtils.getLoginUserId(), req.tournamentId(), req.revision());
        return success(true);
    }

    // ---------------- 员工绑定管理 ----------------

    @Data
    public static class StaffBindUpsertReqVO {
        @NotNull
        private Long shopId;
        /** 会员编号（小程序登录主体） */
        @NotNull @Positive
        private Long userId;
        /** 员工账号编号（system_users，存在且启用才可绑定） */
        @NotNull @Positive
        private Long adminUserId;
        /** DEALER 工作人员 / STAFF 店员 */
        @NotBlank @Size(max = 20)
        private String roleType;
        /** 0 启用 1 停用；不传默认 0 */
        @Min(0) @Max(1)
        private Integer status;
    }

    @Data
    public static class StaffBindDeleteReqVO {
        @NotNull @Positive
        private Long id;
        @NotNull
        private Long shopId;
    }

    @GetMapping("/staff-bind/list")
    @Operation(summary = "员工绑定列表（含启用/停用状态）")
    public CommonResult<List<BarStaffBindingDO>> staffBindList(
            @RequestParam("shopId") @NotNull Long shopId) {
        access.require("bar:staffbind:write", shopId);
        return success(manageService.bindingList(shopId));
    }

    @PostMapping("/staff-bind/upsert")
    @Operation(summary = "录入/换绑员工（shop+user+roleType 唯一；校验员工账号存在且启用）")
    public CommonResult<Long> staffBindUpsert(@RequestBody @Valid StaffBindUpsertReqVO req) {
        access.require("bar:staffbind:write", req.getShopId());
        return success(manageService.bindingUpsert(req.getShopId(), req.getUserId(),
                req.getAdminUserId(), req.getRoleType(), req.getStatus()));
    }

    @PostMapping("/staff-bind/delete")
    @Operation(summary = "删除绑定（逻辑删，实时失效）")
    public CommonResult<Boolean> staffBindDelete(@RequestBody @Valid StaffBindDeleteReqVO req) {
        access.require("bar:staffbind:write", req.getShopId());
        manageService.bindingDelete(req.getId(), req.getShopId());
        return success(true);
    }

    // ---------------- 赛制与奖励管理 ----------------

    @Data
    public static class FormatUpsertReqVO {
        @NotNull
        private Long shopId;
        /** 赛季编号；0 或不传 = 门店默认 */
        @Min(0)
        private Long seasonId;
        @NotBlank @Size(max = 50)
        private String formatCode;
        @NotBlank @Size(max = 50)
        private String formatName;
        @Min(0) @Max(10000)
        private Integer seatPoint;
        @Min(0) @Max(10000)
        private Integer rebuyPoint;
        @Min(0) @Max(10000)
        private Integer firstPoint;
        @Min(0) @Max(10000)
        private Integer secondPoint;
        @Min(0) @Max(10000)
        private Integer thirdPoint;
        @Min(0) @Max(10000)
        private Integer firstWinPoint;
    }

    @Data
    public static class RewardUpsertReqVO {
        @NotNull
        private Long shopId;
        /** 赛季编号；0 或不传 = 门店默认 */
        @Min(0)
        private Long seasonId;
        @NotBlank @Size(max = 50)
        private String formatCode;
        /** 名次 1/2/3 */
        @NotNull @Min(1) @Max(3)
        private Integer rank;
        /** BarAssetType 枚举：BALANCE/DRINK_CARD/TICKET/CHIP/FRAGMENT */
        @NotBlank @Size(max = 20)
        private String assetType;
        /** 券种编号；TICKET 必填，其余固定 0 */
        @Min(0)
        private Long itemId;
        /** 发放数量（单位见 sql/bar-schema.sql 文件头） */
        @NotNull @Positive
        private Long amount;
        /** 0 启用 1 停用；不传默认 0 */
        @Min(0) @Max(1)
        private Integer status;
    }

    @Data
    public static class RewardDeleteReqVO {
        @NotNull @Positive
        private Long id;
        @NotNull
        private Long shopId;
    }

    @GetMapping("/format/list")
    @Operation(summary = "赛制列表（score_rule 全列 + 每赛制的 reward_rule 列表）")
    public CommonResult<List<BarDealerManageService.FormatVO>> formatList(
            @RequestParam("shopId") @NotNull Long shopId) {
        access.require("bar:format:write", shopId);
        return success(manageService.formatList(shopId));
    }

    @PostMapping("/format/upsert")
    @Operation(summary = "新增/更新赛制（shop+season+formatCode 唯一；维护 1/2/3 名积分等）")
    public CommonResult<Long> formatUpsert(@RequestBody @Valid FormatUpsertReqVO req) {
        access.require("bar:format:write", req.getShopId());
        return success(manageService.formatUpsert(req.getShopId(), req.getSeasonId(),
                req.getFormatCode(), req.getFormatName(), req.getSeatPoint(), req.getRebuyPoint(),
                req.getFirstPoint(), req.getSecondPoint(), req.getThirdPoint(), req.getFirstWinPoint()));
    }

    @PostMapping("/format/reward-upsert")
    @Operation(summary = "新增/更新名次奖励规则（shop+season+format+rank+assetType+itemId 唯一）")
    public CommonResult<Long> rewardUpsert(@RequestBody @Valid RewardUpsertReqVO req) {
        access.require("bar:format:write", req.getShopId());
        return success(manageService.rewardUpsert(req.getShopId(), req.getSeasonId(),
                req.getFormatCode(), req.getRank(), req.getAssetType(), req.getItemId(),
                req.getAmount(), req.getStatus()));
    }

    @PostMapping("/format/reward-delete")
    @Operation(summary = "删除名次奖励规则（逻辑删）")
    public CommonResult<Boolean> rewardDelete(@RequestBody @Valid RewardDeleteReqVO req) {
        access.require("bar:format:write", req.getShopId());
        manageService.rewardDelete(req.getId(), req.getShopId());
        return success(true);
    }
}
