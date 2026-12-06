package co.yixiang.yshop.module.bar.controller.admin;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.module.bar.dal.dataobject.BarScoreRuleDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSeasonDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTicketItemDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarScoreRuleMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarTicketItemMapper;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.bar.service.BarAccess;
import co.yixiang.yshop.module.bar.service.BarAssetService;
import co.yixiang.yshop.module.bar.service.job.BarDailyCloseScheduler;
import co.yixiang.yshop.module.bar.service.BarOrderGrantService;
import co.yixiang.yshop.module.bar.service.BarBattlesService;
import co.yixiang.yshop.module.bar.service.BarScoreService;
import co.yixiang.yshop.module.bar.service.BarDealerSettleService;
import co.yixiang.yshop.module.bar.service.BarSeasonService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.*;
import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.module.bar.service.BarAccess;
import co.yixiang.yshop.module.bar.service.BarShopService;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.prepost.PreAuthorize;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

/**
 * 店员/管理端酒馆接口（/admin-api/bar，需管理后台登录态）。
 * 权限：每个入口检查 RBAC 权限点及门店分配，默认拒绝未分配的店员。
 */
@Tag(name = "管理后台 - 酒馆")
@RestController
@RequestMapping("/bar")
@Validated
@RequiredArgsConstructor
public class BarAdminController {
    @jakarta.annotation.Resource
    private co.yixiang.yshop.module.bar.service.BarAdmissionService admissionService;
    @jakarta.annotation.Resource
    private co.yixiang.yshop.module.bar.service.BarDealerService dealerService;
    @jakarta.annotation.Resource
    private co.yixiang.yshop.module.order.api.OrderSkuWaterCardPriceApi waterCardPrices;

    public record WaterCardPriceReqVO(@NotNull @Positive Long shopId, @NotNull @Positive Long skuId,
                                      @Min(0) Integer drinkCardPriceTenths) {}

    @PutMapping("/sku-water-card-price")
    @Operation(summary="只修改本店SKU水卡单价；null关闭兑换")
    @Transactional(rollbackFor=Exception.class)
    public CommonResult<Boolean> setWaterCardPrice(@RequestBody @Valid WaterCardPriceReqVO req) {
        access.require("shop:store-product:update", req.shopId());
        shops.lockShop(req.shopId());
        var active = shops.shops();
        var matched = active.stream().filter(row -> row.get("id") instanceof Number
                && ((Number)row.get("id")).longValue() == req.shopId()).findFirst().orElseThrow(() ->
                co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception(
                        co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.SHOP_NOT_FOUND));
        Object mapping = matched.get("mallShopId");
        if (!(mapping instanceof Number) || ((Number)mapping).longValue() <= 0) throw
                co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception(
                        co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT);
        if (active.stream().filter(row -> row.get("mallShopId") instanceof Number
                && ((Number)row.get("mallShopId")).longValue() == ((Number)mapping).longValue()).count() != 1) throw
                co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception(
                        co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT);
        waterCardPrices.update(((Number)mapping).longValue(), req.skuId(), req.drinkCardPriceTenths());
        return success(true);
    }

    @GetMapping("/table/admission-qr")
    @Operation(summary="生成长期签名入座码；seatNo=0表示桌内自动选座，需券及会员登录")
    public CommonResult<Map<String,String>> admissionQr(@RequestParam("shopId") Long shopId,
            @RequestParam("tableId") Long tableId, @RequestParam(value="seatNo",defaultValue="0") int seatNo) {
        access.require("bar:table:write", shopId);
        return success(Map.of("token", admissionService.longLivedToken(shopId, tableId, seatNo)));
    }

    @GetMapping("/table/dealer-qr")
    @Operation(summary="生成长期 R2 工作人员桌码（工作位张贴；MEMBER 会话扫桌上岗用）")
    public CommonResult<Map<String,String>> dealerQr(@RequestParam("shopId") Long shopId,
            @RequestParam("tableId") Long tableId) {
        access.require("bar:table:write", shopId);
        return success(Map.of("token", dealerService.dealerQrToken(shopId, tableId)));
    }

    private final BarSeasonService seasonService;
    private final BarScoreService scoreService;
    private final BarDealerSettleService dealerSettleService;
    private final BarAssetService assetService;
    private final BarBattlesService battlesService;
    private final BarScoreRuleMapper ruleMapper;
    private final BarAccess barAccess;
    private final BarDailyCloseScheduler dailyCloseScheduler;
    private final BarOrderGrantService orderGrantService;
    private final co.yixiang.yshop.module.bar.service.BarSkuGrantService skuGrantService;
    private final BarTicketItemMapper ticketItemMapper;
    private final BarAccess access;
    private final BarShopService shops;
    private final MemberUserApi members;

    public record ManagementShopVO(Long id, String name, Long mallShopId) {
        public ManagementShopVO(Long id, String name) { this(id, name, null); }
    }
    public record ManagementContextVO(List<ManagementShopVO> shops, List<String> permissions,
                                      boolean globalSchedule) {}

    @GetMapping("/management-context")
    @Operation(summary = "酒馆管理上下文（营业门店范围与现有权限点）")
    public CommonResult<ManagementContextVO> managementContext() {
        access.requireAnyBarPermission();
        List<String> permissions = access.currentBarPermissions();
        boolean superAdmin = access.isSuperAdmin();
        var shopScope = access.currentAdminShops();
        var activeShops = shops.shops();
        List<ManagementShopVO> visibleShops = activeShops.stream()
                .filter(shop -> shop.get("id") instanceof Number)
                .map(shop -> new ManagementShopVO(((Number) shop.get("id")).longValue(),
                        shop.get("name") == null ? "" : String.valueOf(shop.get("name")),
                        uniqueMallShopId(activeShops, shop)))
                .filter(shop -> superAdmin || shopScope.contains(shop.id()))
                .toList();
        boolean globalSchedule = superAdmin
                && permissions.contains("bar:score:read")
                && permissions.contains("bar:score:write");
        return success(new ManagementContextVO(visibleShops, permissions, globalSchedule));
    }

    // A missing or ambiguous mapping must never become a frontend-inferred mall id.
    private Long uniqueMallShopId(List<java.util.Map<String, Object>> active, java.util.Map<String, Object> shop) {
        if (!(shop.get("mallShopId") instanceof Number value) || value.longValue() <= 0) return null;
        long mall = value.longValue();
        long count = active.stream().filter(row -> row.get("mallShopId") instanceof Number id && id.longValue() == mall).count();
        return count == 1 ? mall : null;
    }

    // ---------------- 赛季 ----------------

    @Data
    public static class SeasonCreateReqVO {
        @NotNull
        private Long shopId;
        @NotEmpty
        @Size(max=64)
        private String name;
        @NotNull
        private LocalDateTime startTime;
        @NotNull
        private LocalDateTime endTime;
        @Min(0) @Max(100)
        private Integer inheritRatio;
        @Min(0)
        private Integer inheritCap;
    }

    @PostMapping("/season/create")
    @Operation(summary = "创建赛季（写入默认天梯并继承上赛季分）")
    public CommonResult<Long> createSeason(@RequestBody @Valid SeasonCreateReqVO reqVO) {
        access.require("bar:season:write", reqVO.getShopId());
        return success(seasonService.createSeason(reqVO.getShopId(), reqVO.getName(),
                reqVO.getStartTime(), reqVO.getEndTime(),
                reqVO.getInheritRatio() == null ? 0 : reqVO.getInheritRatio(),
                reqVO.getInheritCap() == null ? 0 : reqVO.getInheritCap()));
    }

    @GetMapping("/season/current")
    @Operation(summary = "当前赛季")
    public CommonResult<BarSeasonDO> currentSeason(@RequestParam("shopId") Long shopId) {
        access.require("bar:season:read", shopId);
        return success(seasonService.currentSeason(shopId));
    }

    // ---------------- 计分规则 ----------------

    @Data
    public static class RuleUpsertReqVO {
        @NotNull
        private Long shopId;
        private Long seasonId;
        @NotEmpty
        @Size(max=50)
        private String formatCode;
        @NotEmpty
        @Size(max=50)
        private String formatName;
        @NotNull @Min(0) @Max(10000)
        private Integer seatPoint = 0;
        @NotNull @Min(0) @Max(10000)
        private Integer rebuyPoint = 0;
        @NotNull @Min(0) @Max(10000)
        private Integer firstPoint = 0;
        @NotNull @Min(0) @Max(10000)
        private Integer secondPoint = 0;
        @NotNull @Min(0) @Max(10000)
        private Integer thirdPoint = 0;
        @NotNull @Min(0) @Max(10000)
        private Integer firstWinPoint = 0;
        /** 计分日（内测 #012）：SUN..SAT 或 DATE:yyyy-MM-dd；空=未指定 */
        @Size(max = 24)
        private String scoreDay;
        /** 计分时间：HH:mm；空=未指定 */
        @Size(max = 5)
        private String scoreTime;
    }

    @PostMapping("/rule/upsert")
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @Operation(summary = "新增/更新赛制计分规则（同 shop+season+format 覆盖）")
    public CommonResult<Long> upsertRule(@RequestBody @Valid RuleUpsertReqVO reqVO) {
        access.require("bar:rule:write",reqVO.getShopId());
        shops.lockShop(reqVO.getShopId());
        if(reqVO.getSeasonId()!=null && reqVO.getSeasonId()!=0L)seasonService.getSeason(reqVO.getShopId(),reqVO.getSeasonId());
        Long seasonId = reqVO.getSeasonId() == null ? 0L : reqVO.getSeasonId();
        BarScoreRuleDO rule = ruleMapper.selectOne(new LambdaQueryWrapper<BarScoreRuleDO>()
                .eq(BarScoreRuleDO::getShopId, reqVO.getShopId())
                .eq(BarScoreRuleDO::getSeasonId, seasonId)
                .eq(BarScoreRuleDO::getFormatCode, reqVO.getFormatCode()));
        boolean create = rule == null;
        if (create) {
            rule = new BarScoreRuleDO();
            rule.setShopId(reqVO.getShopId());
            rule.setSeasonId(seasonId);
            rule.setFormatCode(reqVO.getFormatCode());
        }
        rule.setFormatName(reqVO.getFormatName());
        rule.setSeatPoint(reqVO.getSeatPoint());
        rule.setRebuyPoint(reqVO.getRebuyPoint());
        rule.setFirstPoint(reqVO.getFirstPoint());
        rule.setSecondPoint(reqVO.getSecondPoint());
        rule.setThirdPoint(reqVO.getThirdPoint());
        rule.setFirstWinPoint(reqVO.getFirstWinPoint());
        rule.setStatus(0);
        applyScoringSchedule(rule, reqVO.getScoreDay(), reqVO.getScoreTime());
        if (create) {
            ruleMapper.insert(rule);
        } else {
            ruleMapper.updateById(rule);
        }
        return success(rule.getId());
    }

    /** 内测 #012：计分日/时间格式校验（按周几 SUN..SAT 或 DATE:yyyy-MM-dd；时间 HH:mm）。 */
    static void applyScoringSchedule(BarScoreRuleDO rule, String scoreDay, String scoreTime) {
        if (scoreDay != null && !scoreDay.isBlank()) {
            String day = scoreDay.trim();
            boolean weekday = java.util.regex.Pattern.matches("SUN|MON|TUE|WED|THU|FRI|SAT", day);
            boolean date = java.util.regex.Pattern.matches("DATE:\\d{4}-\\d{2}-\\d{2}", day);
            if (!weekday && !date) throw exception(co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT);
            rule.setScoreDay(day);
        } else {
            rule.setScoreDay(null);
        }
        if (scoreTime != null && !scoreTime.isBlank()) {
            String time = scoreTime.trim();
            if (!java.util.regex.Pattern.matches("([01]\\d|2[0-3]):[0-5]\\d", time)) throw exception(co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT);
            rule.setScoreTime(time);
        } else {
            rule.setScoreTime(null);
        }
    }

    @PostMapping("/rule/delete")
    @Transactional(isolation=org.springframework.transaction.annotation.Isolation.READ_COMMITTED)
    @Operation(summary = "删除赛制计分规则（软删除；已创建赛事继续使用原冻结快照）")
    public CommonResult<Boolean> deleteRule(@RequestParam("shopId") Long shopId,
                                            @RequestParam("id") Long id) {
        access.require("bar:rule:write", shopId);
        shops.lockShop(shopId);
        BarScoreRuleDO rule = ruleMapper.selectById(id);
        if (rule == null || !shopId.equals(rule.getShopId())) throw exception(co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT);
        ruleMapper.deleteById(id);
        return success(true);
    }

    @GetMapping("/rule/list")
    @Operation(summary = "计分规则列表")
    public CommonResult<List<BarScoreRuleDO>> ruleList(@RequestParam("shopId") Long shopId,
                                                       @RequestParam(value = "seasonId", required = false) Long seasonId) {
        access.require("bar:rule:read", shopId);
        return success(ruleMapper.selectList(new LambdaQueryWrapper<BarScoreRuleDO>()
                .eq(BarScoreRuleDO::getShopId, shopId)
                .eq(seasonId != null, BarScoreRuleDO::getSeasonId, seasonId)
                .orderByAsc(BarScoreRuleDO::getId)));
    }

    // ---------------- 赛事 ----------------

    @Data
    public static class TournamentCreateReqVO {
        @NotNull
        private Long shopId;
        @NotEmpty
        @Size(max=50)
        private String formatCode;
        @NotEmpty
        @Size(max=64)
        private String name;
        @NotNull
        private LocalDateTime startTime;
    }

    @PostMapping("/tournament/create")
    @Operation(summary = "创建赛事（冻结当前规则快照）")
    public CommonResult<Long> createTournament(@RequestBody @Valid TournamentCreateReqVO reqVO) {
        access.require("bar:tournament:write", reqVO.getShopId());
        return success(scoreService.createTournament(reqVO.getShopId(), reqVO.getFormatCode(),
                reqVO.getName(), reqVO.getStartTime()));
    }

    @Data
    public static class SettleReqVO {
        @NotNull
        private Long tournamentId;
        @NotEmpty
        @Valid @Size(max=100)
        private List<BarScoreService.SettleItem> items;
    }

    @PostMapping("/tournament/settle")
    @Operation(summary = "结算赛事：userId+rank(1/2/3或null)+seatCount+rebuyCount")
    public CommonResult<BarScoreService.SettleResult> settle(@RequestBody @Valid SettleReqVO reqVO) {
        access.require("bar:tournament:write", scoreService.getTournament(reqVO.getTournamentId()).getShopId());
        return success(scoreService.settle(reqVO.getTournamentId(), reqVO.getItems()));
    }

    @PostMapping("/tournament/void")
    @Operation(summary = "作废赛事（不计分）")
    public CommonResult<Boolean> voidTournament(@RequestParam("id") Long id) {
        access.require("bar:tournament:write", scoreService.getTournament(id).getShopId());
        scoreService.voidTournament(id);
        return success(true);
    }

    @Data
    public static class ScoreAdjustReqVO {
        @NotNull
        private Long shopId;
        @NotNull
        private Long userId;
        private Long seasonId;
        @NotNull
        private Integer delta;
        @Size(max=200)
        private String reason;
    }

    @PostMapping("/score/adjust")
    @Operation(summary = "人工调分（触发段位礼包与 ADJUST 流水）")
    public CommonResult<Integer> adjustScore(@RequestBody @Valid ScoreAdjustReqVO reqVO) {
        access.require("bar:score:write", reqVO.getShopId());
        return success(scoreService.adjustScore(reqVO.getShopId(), reqVO.getUserId(), reqVO.getSeasonId(),
                reqVO.getDelta(), reqVO.getReason()));
    }

    // ---------------- 资产 / 存酒 / 桌台 ----------------

    @Data
    public static class AssetGrantReqVO {
        @NotNull
        private Long shopId;
        @NotNull
        private Long userId;
        @NotEmpty
        private String assetType;
        private Long itemId;
        @NotNull
        private Long qty;
        @Size(max=20)
        private String bizType;
        @NotBlank @Size(max=64)
        private String requestId;
        @Size(max=200)
        private String remark;
    }

    @PostMapping("/asset/grant")
    @Operation(summary = "发放/扣减资产（充值、发奖、调整；qty 负数为扣减，单位见 schema 文件头）")
    public CommonResult<Long> grant(@RequestBody @Valid AssetGrantReqVO reqVO) {
        access.require("bar:asset:write", reqVO.getShopId());
        return success(assetService.changeOnce(reqVO.getShopId(), reqVO.getUserId(),
                assetType(reqVO.getAssetType()),
                reqVO.getItemId() == null ? 0L : reqVO.getItemId(),
                reqVO.getQty(),
                reqVO.getBizType() == null ? "ADJUST" : reqVO.getBizType(),
                null, reqVO.getRemark(), reqVO.getRequestId()));
    }

    @GetMapping("/asset/qty")
    @Operation(summary = "查询某会员某资产余额")
    public CommonResult<Long> qty(@RequestParam("shopId") Long shopId, @RequestParam("userId") Long userId,
                                  @RequestParam("assetType") String assetType,
                                  @RequestParam(value = "itemId", required = false) Long itemId) {
        access.require("bar:asset:read", shopId);
        return success(assetService.getQty(shopId, userId, assetType(assetType), itemId));
    }

    @Data
    public static class WineInReqVO {
        @NotNull
        private Long shopId;
        @NotNull
        private Long userId;
        @NotEmpty
        @Size(max=100)
        private String productName;
        @NotNull
        @Positive
        private Integer quantity;
        @Size(max=200)
        private String remark;
    }



    @GetMapping("/table/qr")
    @Operation(summary = "生成桌台二维码令牌（扫码上桌用，10 分钟有效）")
    public CommonResult<Map<String, String>> tableQr(@RequestParam("shopId") Long shopId,
                                                     @RequestParam("tableId") Long tableId) {
        access.require("bar:table:write", shopId);
        return success(Map.of("token", battlesService.qrToken(shopId, tableId)));
    }

    @PostMapping("/task/daily-settle")
    @Operation(summary = "连续缺席日结（幂等，可重放）")
    public CommonResult<Integer> dailySettle(@RequestParam("shopId") Long shopId,
                                             @RequestParam("date") String date) {
        access.require("bar:score:write", shopId);
        return success(scoreService.dailyAbsentSettle(shopId, LocalDate.parse(date)));
    }

    private BarAssetType assetType(String value) {
        try {return BarAssetType.valueOf(value);} catch(IllegalArgumentException|NullPointerException e) {
            throw co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception(co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.ASSET_TYPE_INVALID);
        }
    }
    @GetMapping("/season/list")
    public CommonResult<List<BarSeasonDO>> seasons(@RequestParam("shopId") Long shopId){
        access.require("bar:season:read",shopId);return success(seasonService.list(shopId));
    }
    @PostMapping("/season/end")
    public CommonResult<Boolean> end(@RequestParam("shopId") Long shopId,@RequestParam("id") Long id){
        access.require("bar:season:write",shopId);seasonService.endSeason(shopId,id);return success(true);
    }
    @GetMapping("/tournament/list")
    public CommonResult<PageResult<co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO>> tournaments(
            @RequestParam("shopId") Long shopId,@RequestParam(value="status",required=false) Integer status,@Valid PageParam pageParam){
        access.require("bar:tournament:read",shopId);
        var page = scoreService.tournaments(shopId,status,pageParam);
        page.getList().forEach(dealerSettleService::populateApprovalInfo);
        return success(page);
    }
    @GetMapping("/tournament/get")
    public CommonResult<co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO> tournament(@RequestParam("id") Long id){
        var t=scoreService.getTournament(id);access.require("bar:tournament:read",t.getShopId());
        dealerSettleService.populateApprovalInfo(t);
        return success(t);
    }
    @GetMapping("/member/wallet")
    public CommonResult<BarAssetService.WalletVO> wallet(@RequestParam("shopId") Long shopId,@RequestParam("userId") Long userId){
        access.require("bar:asset:read",shopId);return success(assetService.wallet(shopId,userId));
    }
    @GetMapping("/member/asset-records")
    public CommonResult<PageResult<BarAssetService.AssetFlowVO>> assetRecords(@RequestParam("shopId") Long shopId,
            @RequestParam("userId") Long userId,@RequestParam(value="assetType",required=false) String type,
            @RequestParam(value="itemId",required=false) Long itemId,@Valid PageParam pageParam){
        access.require("bar:asset:read",shopId);return success(assetService.records(shopId,userId,type,itemId,pageParam));
    }
    @GetMapping("/member/score-records")
    public CommonResult<PageResult<co.yixiang.yshop.module.bar.dal.dataobject.BarScoreFlowDO>> scoreRecords(
            @RequestParam("shopId") Long shopId,@RequestParam("userId") Long userId,
            @RequestParam(value="seasonId",required=false) Long seasonId,@Valid PageParam pageParam){
        access.require("bar:score:read",shopId);return success(scoreService.scoreRecords(shopId,userId,seasonId,pageParam));
    }
    @GetMapping("/member/search")
    public CommonResult<List<co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO>> memberSearch(
            @RequestParam("shopId") Long shopId,@RequestParam("nickname") @Size(min=2,max=32) String nickname){
        access.require("bar:asset:read",shopId);return success(members.getUserListByNickname(nickname).stream().limit(50).toList());
    }
    @GetMapping("/tables")
    @Operation(summary = "查询门店桌台和座位看板")
    public CommonResult<List<BarBattlesService.TableVO>> tables(@RequestParam("shopId") Long shopId) {
        access.require("bar:table:write", shopId);
        return success(battlesService.view(shopId).tables());
    }

    @GetMapping("/table/manage-list")
    @Operation(summary = "[candidate-build] 桌台管理列表（含座位）")
    public CommonResult<List<BarBattlesService.TableVO>> tableManageList(@RequestParam("shopId") Long shopId) {
        access.require("bar:table:write", shopId);
        return success(battlesService.view(shopId).tables());
    }

    @DeleteMapping("/table/manage/delete")
    @Operation(summary = "[candidate-build] 删除桌台（有人入座或局未结束拒绝；座位物理清除，桌台软删留档）")
    public CommonResult<Boolean> tableManageDelete(@RequestParam("shopId") Long shopId,
                                                   @RequestParam("tableId") Long tableId) {
        access.require("bar:table:write", shopId);
        battlesService.deleteTable(shopId, tableId);
        return success(true);
    }

    @PostMapping("/table/manage/upsert")
    @Operation(summary = "[candidate-build] 新增/修改桌台（座位数1-9；有人入座禁调座位数；桌号唯一）")
    public CommonResult<Long> tableManageUpsert(@RequestBody TableUpsertReqVO req) {
        access.require("bar:table:write", req.shopId());
        return success(battlesService.upsertTable(req.shopId(), req.tableId(),
                req.tableCode(), req.name(), req.seatCount(), req.status()));
    }
    @PostMapping("/table/clear")
    public CommonResult<Boolean> clear(@RequestParam("shopId") Long shopId,@RequestParam("tableId") Long tableId){
        access.require("bar:table:write",shopId);battlesService.clear(shopId,tableId);return success(true);
    }
    @GetMapping("/task/closed-days")
    public CommonResult<List<LocalDate>> closedDays(@RequestParam("shopId") Long shopId,@RequestParam("seasonId") Long seasonId){
        access.require("bar:score:read",shopId);return success(scoreService.closedDays(shopId,seasonId));
    }

    // ---------------- 调度管理（运行时开/关/选时间） ----------------

    @GetMapping("/task/schedule")
    @Operation(summary = "查询缺席日结调度状态（enabled/cron/nextFireTime）")
    public CommonResult<Map<String, Object>> schedule(@RequestParam("shopId") Long shopId) {
        access.requireGlobal("bar:score:read");
        return success(dailyCloseScheduler.current());
    }

    @Data
    public static class ScheduleReqVO {
        @NotNull
        private Boolean enabled;
        @NotEmpty
        private String cron;
    }

    @PostMapping("/task/schedule")
    @Operation(summary = "设置缺席日结调度（实时生效，无需重启）")
    public CommonResult<Boolean> schedule(@RequestBody @Valid ScheduleReqVO reqVO) {
        access.requireGlobal("bar:score:write");
        dailyCloseScheduler.apply(reqVO.getEnabled(), reqVO.getCron());
        return success(true);
    }

    // ---------------- 订单联动发放配置与手动兜底 ----------------

    public record TicketItemOptionVO(Long id, String name) {}

    @GetMapping("/ticket-items")
    @PreAuthorize("@ss.hasPermission('bar:asset:read')")
    @Operation(summary = "查询本店启用的酒水券种")
    public CommonResult<List<TicketItemOptionVO>> ticketItems(
            @RequestParam("shopId") @NotNull @Positive Long shopId) {
        access.require("bar:asset:read", shopId);
        shops.requireShop(shopId);
        return success(ticketItemMapper.selectList(new LambdaQueryWrapper<BarTicketItemDO>()
                        .eq(BarTicketItemDO::getShopId, shopId)
                        .eq(BarTicketItemDO::getStatus, 0)
                        .orderByAsc(BarTicketItemDO::getId))
                .stream()
                .map(item -> new TicketItemOptionVO(item.getId(), item.getName()))
                .toList());
    }

    @GetMapping("/sku-grant/list")
    @Operation(summary = "商品→资产发放配置列表")
    public CommonResult<List<co.yixiang.yshop.module.bar.dal.dataobject.BarSkuGrantDO>> skuGrantList(
            @RequestParam("shopId") Long shopId,
            @RequestParam(value = "productId", required = false) Long productId) {
        access.require("bar:asset:read", shopId);
        return success(skuGrantService.list(shopId, productId));
    }

    @Data
    public static class SkuGrantReqVO {
        @NotNull
        private Long shopId;
        @NotNull
        private Long productId;
        @NotEmpty
        private String assetType;
        private Long itemId;
        @NotNull @Positive
        private Long qty;
    }

    @PostMapping("/sku-grant/upsert")
    @Operation(summary = "新增/更新商品发放配置（同店+商品+资产+券种覆盖）")
    public CommonResult<Long> skuGrantUpsert(@RequestBody @Valid SkuGrantReqVO reqVO) {
        access.require("bar:asset:write", reqVO.getShopId());
        return success(skuGrantService.upsert(reqVO.getShopId(), reqVO.getProductId(),
                assetType(reqVO.getAssetType()), reqVO.getItemId(), reqVO.getQty()));
    }

    @DeleteMapping("/sku-grant/delete")
    @Operation(summary = "删除商品发放配置")
    public CommonResult<Boolean> skuGrantDelete(@RequestParam("id") Long id,
                                                @RequestParam("shopId") Long shopId) {
        access.require("bar:asset:write", shopId);
        skuGrantService.delete(id, shopId);
        return success(true);
    }

    @Data
    public static class OrderTriggerReqVO {
        @NotEmpty @Size(max=32)
        private String orderId;
        @Positive
        private Long shopId;
    }

    @PostMapping("/order-grant/trigger")
    @Operation(summary = "手动重放订单联动发放（幂等，自动联动的兜底）")
    public CommonResult<Integer> orderTrigger(@RequestBody @Valid OrderTriggerReqVO reqVO) {
        Long orderShopId = orderGrantService.paidOrderShop(reqVO.getOrderId());
        access.require("bar:asset:write", orderShopId);
        requireRequestedShopMatches(reqVO.getShopId(), orderShopId);
        return success(orderGrantService.onOrderPaid(reqVO.getOrderId()));
    }
    @GetMapping("/order-grant/settings")
    @Operation(summary = "查询门店自动发放开关（默认开启，仅配置商品发放）")
    public CommonResult<Map<String,Object>> grantSettings(@RequestParam("shopId") Long shopId) {
        access.require("bar:asset:read", shopId);
        return success(Map.of("shopId", shopId, "autoEnabled", orderGrantService.autoEnabled(shopId)));
    }

    public record GrantSettingsReq(@NotNull @Positive Long shopId, @NotNull Boolean autoEnabled) {}

    @PostMapping("/order-grant/settings")
    @Operation(summary = "设置门店自动发放开关")
    public CommonResult<Boolean> grantSettings(@RequestBody @Valid GrantSettingsReq req) {
        access.require("bar:asset:write", req.shopId());
        orderGrantService.setAutoEnabled(req.shopId(), req.autoEnabled());
        return success(true);
    }

    @GetMapping("/order-grant/status")
    @Operation(summary = "查询订单发放状态与冻结清单")
    public CommonResult<co.yixiang.yshop.module.bar.dal.dataobject.BarOrderGrantDO> grantStatus(
            @RequestParam("orderId") String orderId,
            @RequestParam(value = "shopId", required = false) @Positive Long shopId) {
        var status = orderGrantService.status(orderId);
        Long orderShopId = status != null ? status.getShopId() : orderGrantService.paidOrderShop(orderId);
        access.require("bar:asset:read", orderShopId);
        requireRequestedShopMatches(shopId, orderShopId);
        return success(status);
    }

    private void requireRequestedShopMatches(Long requestedShopId, Long actualShopId) {
        if (requestedShopId != null && !requestedShopId.equals(actualShopId)) {
            throw co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception(
                    co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    /** [candidate-build] 桌台管理请求体 */
    public record TableUpsertReqVO(Long shopId, Long tableId, String tableCode, String name,
                                   Integer seatCount, Integer status) {}

}
