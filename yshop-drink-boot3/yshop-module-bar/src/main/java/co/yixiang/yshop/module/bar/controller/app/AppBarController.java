package co.yixiang.yshop.module.bar.controller.app;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.security.core.annotations.PreAuthenticated;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.bar.service.BarAssetService;
import co.yixiang.yshop.module.bar.service.BarBattlesService;
import co.yixiang.yshop.module.bar.service.BarRankService;
import co.yixiang.yshop.module.bar.service.BarScoreService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.security.PermitAll;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;

/**
 * 用户端酒馆接口（/app-api/bar）。
 * 未标注 @PermitAll 的接口需要会员登录（Authorization: Bearer {accessToken}）。
 */
@Tag(name = "用户 APP - 酒馆")
@RestController
@RequestMapping("/bar")
@Validated
@RequiredArgsConstructor
public class AppBarController {
    @jakarta.annotation.Resource
    private co.yixiang.yshop.module.bar.service.BarAdmissionService admissionService;

    public record ClaimTicketSeatReqVO(@NotNull @Positive Long shopId,
                                      @NotBlank @Pattern(regexp="[A-Z0-9-]{1,16}") String tableCode,
                                      @NotNull @Min(0) @Max(co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO.MAX_SEAT_NO) Integer seatNo,
                                      @NotNull @Positive Long ticketItemId,
                                      @NotBlank @Pattern(regexp="[A-Za-z0-9_-]{32,64}") String requestId,
                                      @NotBlank @Size(max=256) String token) {}

    @PostMapping("/tables/seats/claim-with-ticket")
    @PreAuthenticated
    @Operation(summary="验签桌码并核销一张入场券、原子入座；seatNo=0自动选座")
    public CommonResult<co.yixiang.yshop.module.bar.service.BarAdmissionService.Receipt> claimWithTicket(
            @RequestBody @Valid ClaimTicketSeatReqVO req) {
        return success(admissionService.claim(req.shopId(), SecurityFrameworkUtils.getLoginUserId(),
                req.tableCode(), req.seatNo(), req.ticketItemId(), req.requestId(), req.token()));
    }

    private final BarAssetService assetService;
    private final BarBattlesService battlesService;
    private final BarRankService rankService;
    private final co.yixiang.yshop.module.bar.service.rank.BarRankPeriodService rankPeriodService;
    private final BarScoreService scoreService;
    private final co.yixiang.yshop.module.bar.service.BarShopService shops;
    private final co.yixiang.yshop.module.bar.service.BarNoticeService noticeService;

    @GetMapping("/shops")
    @PermitAll
    public CommonResult<List<Map<String,Object>>> shops(){return success(shops.shops());}

    // ---------------- 资产 ----------------

    @GetMapping("/wallet")
    @PreAuthenticated
    @Operation(summary = "我的钱包：余额/酒卡/券/游戏币/碎片")
    public CommonResult<BarAssetService.WalletVO> wallet(@RequestParam("shopId") Long shopId) {
        return success(assetService.wallet(shopId, SecurityFrameworkUtils.getLoginUserId()));
    }

    @GetMapping("/asset-records")
    @PreAuthenticated
    @Operation(summary = "资产流水（type=balance/drink_card/ticket/chip/fragment，可带 itemId）")
    public CommonResult<PageResult<BarAssetService.AssetFlowVO>> assetRecords(
            @RequestParam("shopId") Long shopId,
            @RequestParam(value = "assetType", required = false) String assetType,
            @RequestParam(value = "itemId", required = false) Long itemId,
            @Valid PageParam pageParam) {
        return success(assetService.records(shopId, SecurityFrameworkUtils.getLoginUserId(),
                assetType, itemId, pageParam));
    }

    // ---------------- 荣誉榜 / 段位 ----------------

    @GetMapping("/rankings")
    @PermitAll
    @Operation(summary = "荣誉榜：board=tier|card，period=week|month|total")
    public CommonResult<PageResult<BarRankService.RankEntry>> rankings(
            @RequestParam("shopId") Long shopId,
            @RequestParam(value = "board", defaultValue = "tier") String board,
            @RequestParam(value = "period", defaultValue = "total") String period,
            @Valid PageParam pageParam) {
        return success(rankService.rankings(shopId, board, period, pageParam));
    }

    @GetMapping("/notice/list")
    @PermitAll
    @Operation(summary = "店内活动公告（上架内容，排序大者在前）")
    public CommonResult<List<Map<String, Object>>> noticeList(@RequestParam("shopId") Long shopId) {
        return success(noticeService.listOnShelf(shopId).stream()
                .map(notice -> Map.<String, Object>of(
                        "id", notice.getId(),
                        "title", notice.getTitle(),
                        "kicker", notice.getKicker() == null ? "" : notice.getKicker(),
                        "img", notice.getImg() == null ? "" : notice.getImg(),
                        "sortNo", notice.getSortNo() == null ? 0 : notice.getSortNo()))
                .toList());
    }

    @GetMapping("/rank-center")
    @PermitAll
    @Operation(summary = "段位中心：赛季+天梯+规则（登录时附带我的进度）")
    public CommonResult<Map<String, Object>> rankCenter(@RequestParam("shopId") Long shopId) {
        return success(scoreService.rankCenter(shopId, SecurityFrameworkUtils.getLoginUserId()));
    }

    // ---------------- #022/#023 周期化榜单（三端同源：小程序/工作台/导出共用 BarRankPeriodService） ----------------

    /** 目标周期参数：date=周/月的任一营业日（yyyy-MM-dd）；yearMonth=yyyy-MM；year=yyyy；总榜无日期参数。 */
    @GetMapping("/rankings/v2")
    @PermitAll
    @Operation(summary = "周期化榜单：返回周期元信息（含区间文案）+条目+我的排名+是否还有下一页")
    public CommonResult<co.yixiang.yshop.module.bar.service.rank.BarRankPeriodService.RankingsWithPeriodVO> rankingsV2(
            @RequestParam("shopId") Long shopId,
            @RequestParam(value = "board", defaultValue = "tier") String board,
            @RequestParam(value = "period", defaultValue = "total") String period,
            @RequestParam(value = "date", required = false) String date,
            @RequestParam(value = "yearMonth", required = false) String yearMonth,
            @RequestParam(value = "year", required = false) Integer year,
            @Valid PageParam pageParam) {
        LocalDate targetBizDate = resolveTargetBizDate(period, date, yearMonth, year);
        return success(rankPeriodService.rankingsForPeriod(shopId, board, period, targetBizDate,
                SecurityFrameworkUtils.getLoginUserId(), pageParam));
    }

    @GetMapping("/rank-periods")
    @PermitAll
    @Operation(summary = "可用周期列表：有数据的周期集合（供选择器禁用无数据区间）")
    public CommonResult<List<co.yixiang.yshop.module.bar.service.rank.BarRankPeriodService.PeriodOptionVO>> rankPeriods(
            @RequestParam("shopId") Long shopId,
            @RequestParam(value = "type", defaultValue = "week") String type) {
        return success(rankPeriodService.availablePeriods(shopId, type));
    }

    private LocalDate resolveTargetBizDate(String period, String date, String yearMonth, Integer year) {
        LocalDate today = co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.bizDateOf(
                co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now());
        try {
            if (date != null && !date.isBlank()) return LocalDate.parse(date.trim());
            if (yearMonth != null && !yearMonth.isBlank()) {
                return LocalDate.parse(yearMonth.trim() + "-15");
            }
            if (year != null) return LocalDate.of(year, 6, 15);
        } catch (java.time.format.DateTimeParseException badInput) {
            throw exception(INVALID_ARGUMENT);
        }
        return today;
    }

    // ---------------- 赛事 / 桌台 ----------------

    @GetMapping("/battles")
    @PermitAll
    @Operation(summary = "店内比赛看板：桌台+座位图")
    public CommonResult<BarBattlesService.BattlesVO> battles(@RequestParam("shopId") Long shopId) {
        return success(battlesService.view(shopId));
    }

    public record ScanReqVO(@NotNull @Positive Long shopId, @NotBlank @Size(max=256) String token) {
    }

    @PostMapping("/battles/scan")
    @PreAuthenticated
    @Operation(summary = "扫码上桌")
    public CommonResult<BarBattlesService.SeatVO> scan(@RequestBody @Valid ScanReqVO reqVO) {
        return success(battlesService.scanJoin(reqVO.shopId(), SecurityFrameworkUtils.getLoginUserId(), reqVO.token()));
    }

    public record LeaveReqVO(@NotNull @Positive Long shopId, @NotNull @Positive Long tableId,
                             @NotNull @Min(1) @Max(co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO.MAX_SEAT_NO) Integer seatNo) {
    }

    @PostMapping("/battles/leave")
    @PreAuthenticated
    @Operation(summary = "离座")
    public CommonResult<Boolean> leave(@RequestBody @Valid LeaveReqVO reqVO) {
        battlesService.leave(reqVO.shopId(), SecurityFrameworkUtils.getLoginUserId(),
                reqVO.tableId(), reqVO.seatNo());
        return success(true);
    }

    @GetMapping("/journey")
    @PreAuthenticated
    @Operation(summary = "我的征程：本店已结算比赛记录")
    public CommonResult<List<BarScoreService.JourneyEntry>> journey(
            @RequestParam("shopId") Long shopId,
            @RequestParam(value = "seasonId", required = false) Long seasonId) {
        return success(scoreService.journey(shopId, SecurityFrameworkUtils.getLoginUserId(), seasonId));
    }

    @GetMapping("/score-records")
    @PreAuthenticated
    @Operation(summary="完整分值记录")
    public CommonResult<PageResult<co.yixiang.yshop.module.bar.dal.dataobject.BarScoreFlowDO>> scoreRecords(
            @RequestParam("shopId") Long shopId,@RequestParam(value="seasonId",required=false) Long seasonId,@Valid PageParam pageParam) {
        return success(scoreService.scoreRecords(shopId,SecurityFrameworkUtils.getLoginUserId(),seasonId,pageParam));
    }

    @GetMapping("/journey/page")
    @PreAuthenticated
    public CommonResult<PageResult<BarScoreService.JourneyEntry>> journeyPage(
            @RequestParam("shopId") Long shopId,@RequestParam(value="seasonId",required=false) Long seasonId,@Valid PageParam pageParam) {
        return success(scoreService.journeyPage(shopId,SecurityFrameworkUtils.getLoginUserId(),seasonId,pageParam));
    }

    @GetMapping("/my-rank")
    @PreAuthenticated
    public CommonResult<BarRankService.RankEntry> myRank(@RequestParam("shopId") Long shopId,
            @RequestParam(value="board",defaultValue="tier") String board,@RequestParam(value="period",defaultValue="total") String period) {
        return success(rankService.myRank(shopId,SecurityFrameworkUtils.getLoginUserId(),board,period));
    }

    // ---------------- 入场券核销（决策5） ----------------

    public record RedeemReqVO(@NotNull @Positive Long shopId, @NotNull @Positive Long itemId,
                              @Positive Long tableId, @NotBlank @Size(max=64) String requestId) {
    }

    @PostMapping("/tickets/redeem")
    @PreAuthenticated
    @Operation(summary = "核销入场券（一张券一次核销；tableId 可选，用于关联座位上下文）")
    public CommonResult<Boolean> redeemTicket(@RequestBody @Valid RedeemReqVO reqVO) {
        assetService.redeemTicket(reqVO.shopId(), SecurityFrameworkUtils.getLoginUserId(),
                reqVO.itemId(), reqVO.tableId(), reqVO.requestId());
        return success(true);
    }

    // #028：存酒功能已全端剔除（2026-11-18），不再注册 /stored-wine 端点。
}
