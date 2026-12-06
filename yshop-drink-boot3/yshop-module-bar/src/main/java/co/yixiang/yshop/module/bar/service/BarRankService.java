package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.common.pojo.PageResult;
import co.yixiang.yshop.module.bar.dal.dataobject.BarMemberAssetDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarRankScoreDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarScoreFlowDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarMemberAssetMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarRankScoreMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarScoreFlowMapper;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;

/**
 * 荣誉榜：
 * 段位榜 周/月 = 营业日窗口内段位分净增（score_flow 按 biz_date 汇总）；
 * 段位榜 总 = 本赛季累计段位分；酒卡榜 = 当前酒卡余额。
 */
@Service
@RequiredArgsConstructor
public class BarRankService {

    private static final String TIER_UNIT = "分";
    private static final String CARD_UNIT = "0.1张";

    private final BarScoreFlowMapper scoreFlowMapper;
    private final BarRankScoreMapper rankScoreMapper;
    private final BarMemberAssetMapper assetMapper;
    private final BarSeasonService seasonService;
    private final MemberUserApi memberUserApi;

    /** value 保留存储原单位；unit 明确告诉客户端如何展示 value。 */
    public record RankEntry(Integer rank, Long userId, String nickname, String avatar,
                            String unit, long value) {
        /** Keep source compatibility for callers that only used the old three fields. */
        public RankEntry(Long userId, String nickname, long value) {
            this(null, userId, nickname, null, null, value);
        }
    }

    private record RankValue(Long userId, long value, LocalDateTime reachedTime, Long tieId) {
    }

    public PageResult<RankEntry> rankings(Long shopId, String board, String period, PageParam pageParam) {
        if (pageParam == null) {
            throw exception(INVALID_ARGUMENT);
        }
        validateRequest(shopId, board, period, pageParam);
        return "card".equals(board)
                ? cardRank(shopId, pageParam)
                : "total".equals(period)
                ? totalTierRank(shopId, pageParam)
                : windowTierRank(shopId, period, pageParam);
    }

    /**
     * 查询会员在同一榜单口径下的名次。没有资产/流水/赛季积分记录时返回 rank=null、value=0。
     * 周/月榜的用户聚合需要在服务层读取聚合行；常规公开榜单仍使用数据库分页。
     */
    public RankEntry myRank(Long shopId, Long userId, String board, String period) {
        validateRequest(shopId, board, period, null);
        if (userId == null) {
            throw exception(INVALID_ARGUMENT);
        }
        if ("card".equals(board)) {
            return myCardRank(shopId, userId);
        }
        var season = seasonService.currentSeason(shopId);
        if ("total".equals(period)) {
            return myTotalTierRank(shopId, userId, season.getId());
        }
        return myWindowTierRank(shopId, userId, season.getId(), period);
    }

    private PageResult<RankEntry> cardRank(Long shopId, PageParam pageParam) {
        Page<BarMemberAssetDO> page = assetMapper.selectPage(
                new Page<>(pageParam.getPageNo(), pageParam.getPageSize()),
                new LambdaQueryWrapper<BarMemberAssetDO>()
                        .eq(BarMemberAssetDO::getShopId, shopId)
                        .eq(BarMemberAssetDO::getAssetType, "DRINK_CARD")
                        .eq(BarMemberAssetDO::getItemId, 0L)
                        .orderByDesc(BarMemberAssetDO::getQty)
                        .orderByAsc(BarMemberAssetDO::getUpdateTime)
                        .orderByAsc(BarMemberAssetDO::getUserId));
        List<RankValue> values = page.getRecords().stream()
                .map(row -> new RankValue(row.getUserId(), valueOf(row.getQty()), row.getUpdateTime(), row.getId()))
                .toList();
        return new PageResult<>(toEntries(values, page.getCurrent() - 1L, page.getSize(), CARD_UNIT), page.getTotal());
    }

    private PageResult<RankEntry> totalTierRank(Long shopId, PageParam pageParam) {
        var season = seasonService.currentSeason(shopId);
        Page<BarRankScoreDO> page = rankScoreMapper.selectPage(
                new Page<>(pageParam.getPageNo(), pageParam.getPageSize()),
                new LambdaQueryWrapper<BarRankScoreDO>()
                        .eq(BarRankScoreDO::getShopId, shopId)
                        .eq(BarRankScoreDO::getSeasonId, season.getId())
                        .orderByDesc(BarRankScoreDO::getScore)
                        .orderByAsc(BarRankScoreDO::getScoreReachedTime)
                        .orderByAsc(BarRankScoreDO::getUserId));
        List<RankValue> values = page.getRecords().stream()
                .map(row -> new RankValue(row.getUserId(), valueOf(row.getScore()), row.getScoreReachedTime(), row.getId()))
                .toList();
        return new PageResult<>(toEntries(values, page.getCurrent() - 1L, page.getSize(), TIER_UNIT), page.getTotal());
    }

    private PageResult<RankEntry> windowTierRank(Long shopId, String period, PageParam pageParam) {
        var season = seasonService.currentSeason(shopId);
        Page<Map<String, Object>> page = scoreFlowMapper.selectMapsPage(
                new Page<>(pageParam.getPageNo(), pageParam.getPageSize()),
                windowQuery(shopId, season.getId(), period));
        List<RankValue> values = page.getRecords().stream().map(this::toRankValue).toList();
        return new PageResult<>(toEntries(values, page.getCurrent() - 1L, page.getSize(), TIER_UNIT), page.getTotal());
    }

    private RankEntry myCardRank(Long shopId, Long userId) {
        BarMemberAssetDO mine = assetMapper.selectOne(new LambdaQueryWrapper<BarMemberAssetDO>()
                .eq(BarMemberAssetDO::getShopId, shopId)
                .eq(BarMemberAssetDO::getUserId, userId)
                .eq(BarMemberAssetDO::getAssetType, "DRINK_CARD")
                .eq(BarMemberAssetDO::getItemId, 0L));
        if (mine == null) {
            return emptyEntry(userId, CARD_UNIT);
        }
        long value = valueOf(mine.getQty());
        QueryWrapper<BarMemberAssetDO> aheadQuery = new QueryWrapper<BarMemberAssetDO>()
                .eq("shop_id", shopId)
                .eq("asset_type", "DRINK_CARD")
                .eq("item_id", 0L)
                .and(w -> w.gt("qty", value).or(x -> x.eq("qty", value).and(y -> {
                    if (mine.getUpdateTime() == null) {
                        y.isNull("update_time").lt("user_id", mine.getUserId());
                    } else {
                        y.isNull("update_time")
                                .or(z -> z.lt("update_time", mine.getUpdateTime()))
                                .or(z -> z.eq("update_time", mine.getUpdateTime())
                                        .lt("user_id", mine.getUserId()));
                    }
                })));
        long ahead = assetMapper.selectCount(aheadQuery);
        return entry(userId, value, (int) (ahead + 1), CARD_UNIT);
    }

    private RankEntry myTotalTierRank(Long shopId, Long userId, Long seasonId) {
        BarRankScoreDO mine = rankScoreMapper.selectOne(new LambdaQueryWrapper<BarRankScoreDO>()
                .eq(BarRankScoreDO::getShopId, shopId)
                .eq(BarRankScoreDO::getUserId, userId)
                .eq(BarRankScoreDO::getSeasonId, seasonId));
        if (mine == null) {
            return emptyEntry(userId, TIER_UNIT);
        }
        long value = valueOf(mine.getScore());
        QueryWrapper<BarRankScoreDO> aheadQuery = new QueryWrapper<BarRankScoreDO>()
                .eq("shop_id", shopId)
                .eq("season_id", seasonId)
                .and(w -> w.gt("score", value).or(x -> x.eq("score", value).and(y -> {
                    if (mine.getScoreReachedTime() == null) {
                        y.isNull("score_reached_time").lt("user_id", mine.getUserId());
                    } else {
                        y.isNull("score_reached_time")
                                .or(z -> z.lt("score_reached_time", mine.getScoreReachedTime()))
                                .or(z -> z.eq("score_reached_time", mine.getScoreReachedTime())
                                        .lt("user_id", mine.getUserId()));
                    }
                })));
        long ahead = rankScoreMapper.selectCount(aheadQuery);
        return entry(userId, value, (int) (ahead + 1), TIER_UNIT);
    }

    private RankEntry myWindowTierRank(Long shopId, Long userId, Long seasonId, String period) {
        List<RankValue> values = scoreFlowMapper.selectMaps(windowQuery(shopId, seasonId, period)).stream()
                .map(this::toRankValue)
                .toList();
        RankValue mine = values.stream().filter(value -> Objects.equals(value.userId(), userId)).findFirst().orElse(null);
        if (mine == null) {
            return emptyEntry(userId, TIER_UNIT);
        }
        int rank = 1;
        for (RankValue value : values) {
            if (value == mine) {
                break;
            }
            rank++;
        }
        return entry(userId, mine.value(), rank, TIER_UNIT);
    }

    private QueryWrapper<BarScoreFlowDO> windowQuery(Long shopId, Long seasonId, String period) {
        // 内测 #012 / #022：窗口统一由周期解析器给出；此处仅按 [起, 止) 的 biz_date 聚合。
        LocalDate[] window = periodWindow(shopId, period);
        return windowQueryForRange(shopId, seasonId, window[0], window[1]);
    }

    /** #022：周期窗口解析（唯一实现）：week/month/year 由 BarBusinessDay 引擎给出，其余周期不支持窗口。 */
    public LocalDate[] periodWindow(Long shopId, String period) {
        LocalDate bizDate = co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.bizDateOf(
                co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now());
        if ("week".equals(period)) {
            return co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.weekWindowOf(bizDate);
        }
        if ("month".equals(period)) {
            return co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.monthWindowOf(bizDate);
        }
        if ("year".equals(period)) {
            return co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.yearWindowOf(bizDate);
        }
        throw exception(INVALID_ARGUMENT);
    }

    /** #022：显式营业日窗口聚合（唯一 SQL 实现；[起, 止) 左闭右开，排序稳定）。 */
    public QueryWrapper<BarScoreFlowDO> windowQueryForRange(Long shopId, Long seasonId,
                                                            LocalDate windowStart, LocalDate windowEndExcl) {
        return new QueryWrapper<BarScoreFlowDO>()
                .select("user_id", "SUM(delta) AS total_delta",
                        "MAX(CASE WHEN delta <> 0 THEN create_time ELSE NULL END) AS last_reached_time",
                        "MAX(CASE WHEN delta <> 0 THEN id ELSE NULL END) AS last_flow_id")
                .eq("shop_id", shopId)
                .eq("season_id", seasonId)
                .ge("biz_date", windowStart)
                .lt("biz_date", windowEndExcl)
                .groupBy("user_id")
                .orderByDesc("total_delta")
                .orderByAsc("last_reached_time")
                .orderByAsc("last_flow_id")
                .orderByAsc("user_id");
    }

    /** #022：显式窗口分页榜单（与 myWindowTierRank 同一 SQL 同一排序，三端共用）。 */
    public PageResult<RankEntry> rankingsForWindow(Long shopId, Long seasonId,
                                                   LocalDate windowStart, LocalDate windowEndExcl,
                                                   PageParam pageParam) {
        // 分页真计数：MyBatis-Plus 对聚合查询执行 COUNT（distinct user 聚合行数），交叉页不重不漏。
        Page<Map<String, Object>> page = scoreFlowMapper.selectMapsPage(
                new Page<>(pageParam.getPageNo(), pageParam.getPageSize()),
                windowQueryForRange(shopId, seasonId, windowStart, windowEndExcl));
        List<RankValue> values = page.getRecords().stream().map(this::toRankValue).toList();
        List<RankEntry> entries = toEntries(values, page.getCurrent() - 1L, page.getSize(), TIER_UNIT);
        return new PageResult<>(entries, page.getTotal());
    }

    /** #022：显式窗口内我的排名（名次 + 积分；未上榜 rank=null）。 */
    public RankEntry myRankForWindow(Long shopId, Long userId, Long seasonId,
                                     LocalDate windowStart, LocalDate windowEndExcl) {
        List<RankValue> values = scoreFlowMapper.selectMaps(windowQueryForRange(shopId, seasonId,
                windowStart, windowEndExcl)).stream().map(this::toRankValue).toList();
        RankValue mine = values.stream().filter(value -> Objects.equals(value.userId(), userId)).findFirst().orElse(null);
        if (mine == null) {
            return emptyEntry(userId, TIER_UNIT);
        }
        int rank = 1;
        for (RankValue value : values) {
            if (value == mine) break;
            rank++;
        }
        return entry(userId, mine.value(), rank, TIER_UNIT);
    }

    private RankValue toRankValue(Map<String, Object> row) {
        return new RankValue(number(row.get("user_id")), number(row.get("total_delta")),
                toDateTime(row.get("last_reached_time")), number(row.get("last_flow_id")));
    }

    private List<RankEntry> toEntries(List<RankValue> values, long pageOffset, long pageSize, String unit) {
        List<Long> ids = values.stream().map(RankValue::userId).filter(Objects::nonNull).toList();
        Map<Long, MemberUserRespDTO> members = ids.isEmpty() ? Map.of() : memberUserApi.getUserMap(ids);
        return values.stream().map(value -> {
            MemberUserRespDTO member = members.get(value.userId());
            Integer rank = Math.toIntExact(pageOffset * pageSize + values.indexOf(value) + 1L);
            // 2026-11-16：排行榜回传会员头像（此前固定 null，导致小程序端永远显示默认头像）
            return new RankEntry(rank, value.userId(), member == null ? null : member.getNickname(),
                    member == null ? null : publicAvatar(member.getAvatar()), unit, value.value());
        }).toList();
    }

    private RankEntry entry(Long userId, long value, int rank, String unit) {
        MemberUserRespDTO member = memberUserApi.getUser(userId);
        return new RankEntry(rank, userId, member == null ? null : member.getNickname(),
                member == null ? null : publicAvatar(member.getAvatar()), unit, value);
    }

    private RankEntry emptyEntry(Long userId, String unit) {
        MemberUserRespDTO member = memberUserApi.getUser(userId);
        return new RankEntry(null, userId, member == null ? null : member.getNickname(),
                member == null ? null : publicAvatar(member.getAvatar()), unit, 0L);
    }

    /**
     * 排行榜只回传真机可访问的头像：历史测试数据里存在 http://127.0.0.1|localhost 的内网地址，
     * 直接下发会让客户端裂图。这类地址按「无头像」处理，由客户端回落品牌默认头像。
     */
    static String publicAvatar(String avatar) {
        if (avatar == null) {
            return null;
        }
        String value = avatar.trim();
        if (value.isEmpty()) {
            return null;
        }
        String lower = value.toLowerCase();
        if (lower.contains("127.0.0.1") || lower.contains("localhost")) {
            return null;
        }
        return value;
    }

    private void validateRequest(Long shopId, String board, String period, PageParam pageParam) {
        if (shopId == null || (!"tier".equals(board) && !"card".equals(board))
                || (!"week".equals(period) && !"month".equals(period) && !"year".equals(period)
                && !"total".equals(period))) {
            throw exception(INVALID_ARGUMENT);
        }
        if ("card".equals(board) && !"total".equals(period)) {
            throw exception(INVALID_ARGUMENT);
        }
        if (pageParam != null && (pageParam.getPageNo() == null || pageParam.getPageNo() < 1
                || pageParam.getPageSize() == null || pageParam.getPageSize() < 1
                || pageParam.getPageSize() > 100)) {
            throw exception(INVALID_ARGUMENT);
        }
    }

    private long valueOf(Number value) {
        return value == null ? 0L : value.longValue();
    }

    private Long number(Object value) {
        return value instanceof Number number ? number.longValue() : value == null ? null : Long.valueOf(value.toString());
    }

    private LocalDateTime toDateTime(Object value) {
        if (value instanceof LocalDateTime time) {
            return time;
        }
        if (value instanceof java.sql.Timestamp timestamp) {
            return timestamp.toLocalDateTime();
        }
        return null;
    }
}
