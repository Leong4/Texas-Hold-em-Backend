package co.yixiang.yshop.module.bar.controller.admin;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.module.bar.service.engine.BarRankPeriodConfigService;
import co.yixiang.yshop.module.bar.service.rank.BarRankPeriodService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;
import static co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils.getLoginUserNickname;

/**
 * #022/#023 v3 排行榜周期体系 · 工作台接口。
 * 榜单数据与小程序**同源**（同一个 BarRankPeriodService，禁止另写 SQL）；导出由前端基于同一响应生成 CSV。
 */
@RestController
@RequestMapping("/bar/rank-period")
@Validated
@RequiredArgsConstructor
@Slf4j
@Tag(name = "工作台 - 排行榜周期体系")
public class BarRankPeriodAdminController {

    private final BarRankPeriodService rankPeriodService;
    private final BarRankPeriodConfigService configService;

    @Data
    public static class PeriodConfigReqVO {
        /** 营业日切分点（0-23 小时；次日切分点前归前一营业日）。null=不修改 */
        @Min(value = 0, message = "营业日切分点须在 0-23 之间")
        @Max(value = 23, message = "营业日切分点须在 0-23 之间")
        private Integer cutoffHour;
        /** 周起始日（0=周日…6=周六）。null=不修改 */
        @Min(value = 0, message = "周起始日须在 0-6 之间（0=周日）")
        @Max(value = 6, message = "周起始日须在 0-6 之间（0=周日）")
        private Integer weekStartDay;
        /** 年榜开关。null=不修改 */
        private Boolean yearEnabled;
    }

    @GetMapping("/config")
    @PreAuthorize("@ss.hasPermission('bar:rank-period:read')")
    @Operation(summary = "读取周期规则配置")
    public CommonResult<BarRankPeriodConfigService.PeriodConfigSnapshot> getConfig() {
        return success(configService.currentSnapshot());
    }

    @PostMapping("/config")
    @Operation(summary = "保存周期规则配置（只影响新周期；历史榜单不重算；留操作记录）")
    @PreAuthorize("@ss.hasPermission('bar:rank-period:write')")
    public CommonResult<BarRankPeriodConfigService.PeriodConfigSnapshot> saveConfig(
            @RequestBody @Validated PeriodConfigReqVO reqVO) {
        String operator = getLoginUserNickname();
        BarRankPeriodConfigService.PeriodConfigSnapshot snapshot =
                configService.save(reqVO.getCutoffHour(), reqVO.getWeekStartDay(),
                        reqVO.getYearEnabled(), operator);
        // 规则变更按需失效周期榜单缓存（历史数据不变，仅口径视图刷新）。
        rankPeriodService.invalidateRankCache();
        return success(snapshot);
    }

    /** type=week|month|year|total；周期类型选择器数据源（无数据周期由前端置灰）。 */
    @GetMapping("/periods")
    @PreAuthorize("@ss.hasPermission('bar:rank-period:read')")
    @Operation(summary = "可用周期列表（有数据的周期集合）")
    public CommonResult<List<BarRankPeriodService.PeriodOptionVO>> periods(
            @RequestParam("shopId") Long shopId,
            @RequestParam(value = "type", defaultValue = "week") @NotBlank
            @Pattern(regexp = "week|month|year|total", message = "周期类型仅支持 week/month/year/total") String type) {
        return success(rankPeriodService.availablePeriods(shopId, type));
    }

    /** 榜单查询：与小程序同源（同一服务方法；目标周期由 date/yearMonth/year 指定，总榜无日期参数）。 */
    @GetMapping("/rankings")
    @PreAuthorize("@ss.hasPermission('bar:rank-period:read')")
    @Operation(summary = "周期化榜单查询（周期信息+条目+我的排名+是否有下一页）")
    public CommonResult<BarRankPeriodService.RankingsWithPeriodVO> rankings(
            @RequestParam("shopId") Long shopId,
            @RequestParam(value = "board", defaultValue = "tier") String board,
            @RequestParam(value = "period", defaultValue = "total")
            @Pattern(regexp = "week|month|year|total", message = "周期类型仅支持 week/month/year/total") String period,
            @RequestParam(value = "date", required = false)
            @Pattern(regexp = "\\d{4}-\\d{2}-\\d{2}", message = "date 须为 yyyy-MM-dd") String date,
            @RequestParam(value = "yearMonth", required = false)
            @Pattern(regexp = "\\d{4}-\\d{2}", message = "yearMonth 须为 yyyy-MM") String yearMonth,
            @RequestParam(value = "year", required = false) Integer year,
            @Valid PageParam pageParam) {
        LocalDate targetBizDate = resolveTargetBizDate(period, date, yearMonth, year);
        return success(rankPeriodService.rankingsForPeriod(shopId, board, period, targetBizDate, null, pageParam));
    }

    private LocalDate resolveTargetBizDate(String period, String date, String yearMonth, Integer year) {
        LocalDate today = co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.bizDateOf(
                co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now());
        try {
            if (date != null && !date.isBlank()) return LocalDate.parse(date.trim());
            if (yearMonth != null && !yearMonth.isBlank()) return LocalDate.parse(yearMonth.trim() + "-15");
            if (year != null) return LocalDate.of(year, 6, 15);
        } catch (java.time.format.DateTimeParseException badInput) {
            throw co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil
                    .exception(co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT);
        }
        return today;
    }
}
