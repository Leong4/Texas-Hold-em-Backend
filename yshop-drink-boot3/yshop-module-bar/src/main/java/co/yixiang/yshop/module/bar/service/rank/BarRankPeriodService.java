package co.yixiang.yshop.module.bar.service.rank;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.framework.common.util.json.JsonUtils;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSeasonDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarScoreFlowDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarScoreFlowMapper;
import co.yixiang.yshop.module.bar.service.BarRankService;
import co.yixiang.yshop.module.bar.service.BarSeasonService;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import co.yixiang.yshop.module.bar.service.engine.BarRankPeriod;
import co.yixiang.yshop.module.bar.service.engine.BarRankPeriodConfigService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;

/**
 * #022/#023 v3 排行榜周期体系：周期化榜单查询 + 可用周期列表 + 缓存。
 *
 * 数据一致性：小程序（AppBarController /rankings/v2）、工作台（BarRankPeriodAdminController /rankings）
 * 都调用本服务的同一方法；导出（工作台）同样走这里 —— 三端同源。
 *
 * 排序稳定：积分降序，同分同名次（1,2,2,4），同名次按首次达标时间升序，再按最后一条流水 id、用户 id 兜底
 * （SQL 排序见 BarRankService.windowQueryForRange）。
 * 缓存：key = bar:rank:period:v1:{shopId}:{board}:{type}:{周期标识}:{pageNo}:{pageSize}；
 * 当前周期 TTL 60s，历史周期 TTL 10min；规则变更时全前缀失效（见 config write）。
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class BarRankPeriodService {

    private static final String CACHE_PREFIX = "bar:rank:period:v1:";
    private static final Duration CURRENT_PERIOD_TTL = Duration.ofSeconds(60);
    private static final Duration HISTORY_PERIOD_TTL = Duration.ofMinutes(10);
    private static final Set<String> SUPPORTED_TYPES =
            Set.of(BarRankPeriod.TYPE_WEEK, BarRankPeriod.TYPE_MONTH, BarRankPeriod.TYPE_YEAR, BarRankPeriod.TYPE_TOTAL);

    private final BarRankService rankService;
    private final BarSeasonService seasonService;
    private final BarRankPeriodConfigService configService;
    private final BarScoreFlowMapper scoreFlowMapper;
    private final StringRedisTemplate stringRedisTemplate;

    /** 周期元信息（三端展示一致：区间文案/起止/是否当前）。 */
    public record PeriodVO(String type, String key, String startDate, String endDateExcl,
                           String startDateTime, String endDateTime, String displayText, boolean current) {}

    /** 榜单条目（排名/头像/昵称/积分；缺失给默认值；不含手机号）。 */
    public record EntryVO(Integer rank, Long userId, String nickname, String avatar, String unit, long value) {}

    /** 我的排名：名次 + 积分 + 是否上榜。 */
    public record MyRankVO(Integer rank, long value, boolean onBoard) {}

    /** 榜单查询响应：周期信息 + 条目 + 我的排名 + 是否还有下一页。 */
    public record RankingsWithPeriodVO(PeriodVO period, List<EntryVO> list, Long total,
                                       MyRankVO my, boolean hasNextPage) {}

    /** 可用周期选项（选择器用；hasData 由 distinct biz_date 推导，无数据周期由前端置灰）。 */
    public record PeriodOptionVO(String type, String key, String startDate, String endDateExcl,
                                 String displayText, boolean current) {}

    /** 解析目标周期（targetBizDate 为空 = 当前周期）。 */
    public BarRankPeriod resolvePeriod(String periodType, LocalDate targetBizDate) {
        if (!SUPPORTED_TYPES.contains(periodType)) {
            throw exception(INVALID_ARGUMENT);
        }
        if (BarRankPeriod.TYPE_YEAR.equals(periodType) && !configService.yearEnabled()) {
            throw exception(INVALID_ARGUMENT);
        }
        LocalDate target = targetBizDate != null ? targetBizDate : configService.currentBizDate();
        boolean current = targetBizDate == null
                || target.equals(configService.currentBizDate());
        return switch (periodType) {
            case BarRankPeriod.TYPE_WEEK -> BarRankPeriod.weekOf(target, configService.weekStartDay(), current);
            case BarRankPeriod.TYPE_MONTH -> BarRankPeriod.monthOf(target, current);
            case BarRankPeriod.TYPE_YEAR -> BarRankPeriod.yearOf(target, current);
            default -> BarRankPeriod.totalOf(current);
        };
    }

    private PeriodVO toPeriodVO(BarRankPeriod period) {
        int cutoff = configService.cutoffHour();
        String startIso = period.getStartDate() == null ? null : period.startDateTime(cutoff).toString();
        String endIso = period.getEndDateExcl() == null ? null : period.endDateTimeExcl(cutoff).toString();
        return new PeriodVO(period.getType(), period.getKey(),
                period.getStartDate() == null ? null : period.getStartDate().toString(),
                period.getEndDateExcl() == null ? null : period.getEndDateExcl().minusDays(1).toString(),
                startIso, endIso, period.displayText(), period.isCurrent());
    }

    /** 榜单查询（三端共用唯一入口）。 */
    public RankingsWithPeriodVO rankingsForPeriod(Long shopId, String board, String periodType,
                                                  LocalDate targetBizDate, Long viewerId, PageParam pageParam) {
        if (pageParam == null) throw exception(INVALID_ARGUMENT);
        BarRankPeriod period = resolvePeriod(periodType, targetBizDate);
        String cacheKey = CACHE_PREFIX + shopId + ":" + board + ":" + period.getType() + ":"
                + period.getKey() + ":" + viewerId + ":" + pageParam.getPageNo() + ":" + pageParam.getPageSize();

        // 缓存命中（当前周期短 TTL / 历史长 TTL）
        try {
            String cached = stringRedisTemplate.opsForValue().get(cacheKey);
            if (cached != null) {
                RankingsWithPeriodVO vo = JsonUtils.parseObject(cached, RankingsWithPeriodVO.class);
                if (vo != null) return vo;
            }
        } catch (Exception cacheFailure) {
            log.warn("[barRankPeriod][缓存读取失败，降级直查 key={}]", cacheKey, cacheFailure);
        }

        PageResult<BarRankService.RankEntry> page = loadPage(shopId, board, period, viewerId, pageParam);
        List<EntryVO> list = page.getList().stream()
                .map(entry -> new EntryVO(entry.rank(), entry.userId(),
                        entry.nickname() == null ? "微信用户" : entry.nickname(),
                        entry.avatar() == null ? "" : entry.avatar(),
                        entry.unit() == null ? "" : entry.unit(), entry.value()))
                .toList();
        MyRankVO my = buildMyRank(shopId, board, period, viewerId);
        boolean hasNextPage = (pageNoOf(pageParam) * 1L) < page.getTotal();
        RankingsWithPeriodVO vo = new RankingsWithPeriodVO(toPeriodVO(period), list, page.getTotal(), my, hasNextPage);

        Duration ttl = period.isCurrent() ? CURRENT_PERIOD_TTL : HISTORY_PERIOD_TTL;
        try {
            stringRedisTemplate.opsForValue().set(cacheKey, JsonUtils.toJsonString(vo), ttl);
        } catch (Exception cacheFailure) {
            log.warn("[barRankPeriod][缓存写入失败 key={}]", cacheKey, cacheFailure);
        }
        return vo;
    }

    private int pageNoOf(PageParam pageParam) {
        return pageParam.getPageNo() == null ? 1 : pageParam.getPageNo();
    }

    private PageResult<BarRankService.RankEntry> loadPage(Long shopId, String board, BarRankPeriod period,
                                                          Long viewerId, PageParam pageParam) {
        BarSeasonDO season = seasonService.currentSeason(shopId);
        Long seasonId = season == null ? null : season.getId();
        if (BarRankPeriod.TYPE_TOTAL.equals(period.getType())) {
            // 总榜：当前赛季全部历史累计（既有唯一实现）。
            return rankService.rankings(shopId, board, "total", pageParam);
        }
        int cutoff = configService.cutoffHour();
        LocalDate windowStart = period.getStartDate();
        LocalDate windowEndExcl = period.getEndDateExcl();
        if (windowStart == null || windowEndExcl == null) throw exception(INVALID_ARGUMENT);
        // 按营业日窗口聚合（biz_date 落库归属；[起, 止) 左闭右开）。
        return rankService.rankingsForWindow(shopId, seasonId, windowStart, windowEndExcl, pageParam);
    }

    private MyRankVO buildMyRank(Long shopId, String board, BarRankPeriod period, Long viewerId) {
        if (viewerId == null) return new MyRankVO(null, 0L, false);
        BarSeasonDO season = seasonService.currentSeason(shopId);
        Long seasonId = season == null ? null : season.getId();
        BarRankService.RankEntry my;
        if (BarRankPeriod.TYPE_TOTAL.equals(period.getType())) {
            my = rankService.myRank(shopId, viewerId, board, "total");
        } else if (period.getStartDate() == null) {
            return new MyRankVO(null, 0L, false);
        } else {
            my = rankService.myRankForWindow(shopId, viewerId, seasonId,
                    period.getStartDate(), period.getEndDateExcl());
        }
        boolean onBoard = my.rank() != null;
        return new MyRankVO(my.rank(), my.value(), onBoard);
    }

    /** 可用周期列表：有数据的周期集合（按含数据的 biz_date 推导），降序，供选择器禁用无数据区间。 */
    public List<PeriodOptionVO> availablePeriods(Long shopId, String periodType) {
        if (!SUPPORTED_TYPES.contains(periodType)) throw exception(INVALID_ARGUMENT);
        BarSeasonDO season = seasonService.currentSeason(shopId);
        Long seasonId = season == null ? null : season.getId();
        if (BarRankPeriod.TYPE_TOTAL.equals(periodType)) {
            BarRankPeriod total = BarRankPeriod.totalOf(true);
            return List.of(new PeriodOptionVO(total.getType(), total.getKey(), null, null, total.displayText(), true));
        }

        // 取当前赛季内有分值流水的营业日集合（去重），再归入周期并去重。
        QueryWrapper<BarScoreFlowDO> query = new QueryWrapper<BarScoreFlowDO>()
                .select("DISTINCT biz_date AS biz_date")
                .eq("shop_id", shopId);
        if (seasonId != null) query.eq("season_id", seasonId);
        List<LocalDate> bizDates = scoreFlowMapper.selectMaps(query).stream()
                .map(row -> row.get("biz_date"))
                .filter(Objects::nonNull)
                .map(v -> v instanceof LocalDate d ? d
                        : v instanceof java.sql.Date d2 ? d2.toLocalDate()
                        : LocalDate.parse(String.valueOf(v).substring(0, 10)))
                .distinct()
                .sorted(Comparator.reverseOrder())
                .toList();

        int weekStartDay = configService.weekStartDay();
        LinkedHashMap<String, PeriodOptionVO> options = new LinkedHashMap<>();
        LocalDate today = configService.currentBizDate();
        for (LocalDate bizDate : bizDates) {
            BarRankPeriod period = switch (periodType) {
                case BarRankPeriod.TYPE_WEEK -> BarRankPeriod.weekOf(bizDate, weekStartDay,
                        bizDate.equals(BarRankPeriod.weekOf(today, weekStartDay, true).getStartDate()));
                case BarRankPeriod.TYPE_MONTH -> BarRankPeriod.monthOf(bizDate,
                        bizDate.equals(BarRankPeriod.monthOf(today, true).getStartDate()));
                case BarRankPeriod.TYPE_YEAR -> BarRankPeriod.yearOf(bizDate,
                        bizDate.equals(BarRankPeriod.yearOf(today, true).getStartDate()));
                default -> BarRankPeriod.totalOf(true);
            };
            options.putIfAbsent(period.getKey(), new PeriodOptionVO(period.getType(), period.getKey(),
                    period.getStartDate() == null ? null : period.getStartDate().toString(),
                    period.getEndDateExcl() == null ? null : period.getEndDateExcl().minusDays(1).toString(),
                    period.displayText(), period.isCurrent()));
        }
        return new ArrayList<>(options.values());
    }

    /** 规则变更后按需失效：全部周期榜单缓存清除（历史周期数据不变，仅视图口径变化）。 */
    public void invalidateRankCache() {
        try {
            Set<String> keys = stringRedisTemplate.keys(CACHE_PREFIX + "*");
            if (keys != null && !keys.isEmpty()) {
                stringRedisTemplate.delete(keys);
            }
        } catch (Exception failure) {
            log.warn("[barRankPeriod][缓存失效失败（TTL 兜底）]", failure);
        }
    }
}
