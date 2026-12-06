package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.dataobject.BarRankScoreDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarScoreFlowDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarSeasonDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTierConfigDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarRankScoreMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarScoreFlowMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarSeasonMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarTierConfigMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.SEASON_NOT_FOUND;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.SEASON_TIME_INVALID;

/**
 * 赛季与段位天梯：天梯按赛季隔离；创建赛季时写入默认天梯并按比例继承上赛季分。
 */
@Service
@RequiredArgsConstructor
public class BarSeasonService {

    private final BarSeasonMapper seasonMapper;
    private final BarTierConfigMapper tierMapper;
    private final BarRankScoreMapper rankScoreMapper;
    private final BarScoreFlowMapper scoreFlowMapper;
    private final BarShopService shops;
    private final co.yixiang.yshop.module.bar.dal.mysql.BarDayCloseMapper dayCloseMapper;
    private final co.yixiang.yshop.module.bar.dal.mysql.BarTournamentMapper tournamentMapper;

    /** 默认天梯（对齐上头观察值；gift_json 资产单位：DRINK_CARD=0.1张，CHIP=个，TICKET=铂金券张数 item_id=1） */
    public static final List<TierSeed> DEFAULT_LADDER = List.of(
            new TierSeed(0, "坚韧黑铁IV", "", ""),
            new TierSeed(30, "坚韧黑铁III", "", ""),
            new TierSeed(60, "坚韧黑铁II", "", ""),
            new TierSeed(90, "坚韧黑铁I", "", ""),
            new TierSeed(130, "英勇黄铜IV", "酒卡 x3", "{\"DRINK_CARD\":30}"),
            new TierSeed(170, "英勇黄铜III", "", ""),
            new TierSeed(210, "英勇黄铜II", "", ""),
            new TierSeed(250, "英勇黄铜I", "", ""),
            new TierSeed(300, "不屈白银IV", "酒卡 x5", "{\"DRINK_CARD\":50}"),
            new TierSeed(350, "不屈白银III", "", ""),
            new TierSeed(400, "不屈白银II", "", ""),
            new TierSeed(450, "不屈白银I", "", ""),
            new TierSeed(510, "荣耀黄金IV", "酒卡 x10", "{\"DRINK_CARD\":100}"),
            new TierSeed(570, "荣耀黄金III", "", ""),
            new TierSeed(630, "荣耀黄金II", "", ""),
            new TierSeed(690, "荣耀黄金I", "", ""),
            new TierSeed(770, "华贵铂金IV", "酒卡x1+88元铂金酒水券",
                    "{\"DRINK_CARD\":10,\"TICKET\":1,\"CHIP\":2000}")
    );

    public record TierSeed(int threshold, String name, String giftDesc, String giftJson) {
    }

    @Transactional
    public Long createSeason(Long shopId, String name, LocalDateTime start, LocalDateTime end,
                             int inheritRatio, int inheritCap) {
        shops.lockShop(shopId);
        if (start == null || end == null || !start.toLocalTime().equals(java.time.LocalTime.NOON)
                || !end.toLocalTime().equals(java.time.LocalTime.NOON) || inheritRatio < 0 || inheritRatio > 100
                || inheritCap < 0 || !end.isAfter(start)) {
            throw exception(SEASON_TIME_INVALID);
        }
        // Inheritance is a final snapshot, not a prediction of a still-active season.
        if (inheritRatio > 0 && start.isAfter(co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now())) throw exception(SEASON_TIME_INVALID);
        long overlap = seasonMapper.selectCount(new LambdaQueryWrapper<BarSeasonDO>()
                .eq(BarSeasonDO::getShopId, shopId).lt(BarSeasonDO::getStartTime, end)
                .gt(BarSeasonDO::getEndTime, start));
        if (overlap > 0) throw exception(SEASON_TIME_INVALID);
        // Existing elapsed seasons stay readable by event time, but no longer active.
        seasonMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<BarSeasonDO>()
                .set(BarSeasonDO::getStatus, 1).eq(BarSeasonDO::getShopId, shopId)
                .le(BarSeasonDO::getEndTime, co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now()));
        BarSeasonDO season = new BarSeasonDO();
        season.setShopId(shopId);
        season.setName(name);
        season.setStartTime(start);
        season.setEndTime(end);
        season.setInheritRatio(inheritRatio);
        season.setInheritCap(inheritCap);
        season.setStatus(0);
        seasonMapper.insert(season);
        // 默认天梯
        for (TierSeed seed : DEFAULT_LADDER) {
            BarTierConfigDO cfg = new BarTierConfigDO();
            cfg.setSeasonId(season.getId());
            cfg.setThreshold(seed.threshold());
            cfg.setName(seed.name());
            cfg.setGiftDesc(seed.giftDesc());
            cfg.setGiftJson(seed.giftJson());
            tierMapper.insert(cfg);
        }
        // 继承上一赛季分
        applyInheritance(shopId, season.getId(), start, inheritRatio, inheritCap);
        return season.getId();
    }

    private void applyInheritance(Long shopId, Long newSeasonId, LocalDateTime start, int ratio, int cap) {
        BarSeasonDO prev = seasonMapper.selectOne(new LambdaQueryWrapper<BarSeasonDO>()
                .eq(BarSeasonDO::getShopId, shopId)
                .ne(BarSeasonDO::getId, newSeasonId)
                .le(BarSeasonDO::getEndTime, start)
                .le(BarSeasonDO::getEndTime, co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now())
                .orderByDesc(BarSeasonDO::getEndTime)
                .last("LIMIT 1"));
        if (prev == null || ratio <= 0) {
            return;
        }
        if (tournamentMapper.selectCount(new LambdaQueryWrapper<co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO>()
                .eq(co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO::getShopId,shopId)
                .eq(co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO::getSeasonId,prev.getId())
                .lt(co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO::getStatus,2)) > 0)
            throw exception(co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.OUT_OF_ORDER);
        long expectedDays=java.time.temporal.ChronoUnit.DAYS.between(prev.getStartTime().toLocalDate(),prev.getEndTime().toLocalDate());
        if(dayCloseMapper.countClosed(shopId,prev.getId(),prev.getStartTime().toLocalDate(),prev.getEndTime().toLocalDate())!=expectedDays)
            throw exception(co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.OUT_OF_ORDER);
        List<BarRankScoreDO> prevScores = rankScoreMapper.selectList(new LambdaQueryWrapper<BarRankScoreDO>()
                .eq(BarRankScoreDO::getShopId, shopId)
                .eq(BarRankScoreDO::getSeasonId, prev.getId())
                .gt(BarRankScoreDO::getScore, 0));
        for (BarRankScoreDO ps : prevScores) {
            int inherited = (int) ((long) ps.getScore() * ratio / 100);
            if (cap > 0) {
                inherited = Math.min(inherited, cap);
            }
            if (inherited <= 0) {
                continue;
            }
            BarRankScoreDO ns = new BarRankScoreDO();
            ns.setShopId(shopId);
            ns.setUserId(ps.getUserId());
            ns.setSeasonId(newSeasonId);
            ns.setScore(inherited);
            ns.setTierName(null);
            // Inherited points do not issue old tier gifts. New gains cross from this baseline.
            BarTierConfigDO inheritedTier = tierOf(ladder(newSeasonId), inherited);
            ns.setTierName(inheritedTier.getName());
            ns.setTierThreshold(inheritedTier.getThreshold());
            ns.setScoreReachedTime(start);
            rankScoreMapper.insert(ns);
            BarScoreFlowDO flow = new BarScoreFlowDO();
            flow.setShopId(shopId);
            flow.setUserId(ps.getUserId());
            flow.setSeasonId(newSeasonId);
            flow.setDelta(inherited);
            flow.setAfterScore(inherited);
            flow.setBizType("INHERIT");
            flow.setBizId(prev.getId());
            flow.setReason("赛季继承 " + prev.getName());
            flow.setBizDate(co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.bizDateOf(start));
            scoreFlowMapper.insert(flow);
        }
    }

    public BarSeasonDO currentSeason(Long shopId) {
        BarSeasonDO season = seasonAt(shopId, co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now());
        if (season.getStatus() != 0) throw exception(SEASON_NOT_FOUND);
        return season;
    }

    /** Historical/future event ownership uses event time, never the request clock. */
    public BarSeasonDO seasonAt(Long shopId, LocalDateTime time) {
        shops.requireShop(shopId);
        if (time == null) throw exception(SEASON_TIME_INVALID);
        List<BarSeasonDO> found = seasonMapper.selectList(new LambdaQueryWrapper<BarSeasonDO>()
                .eq(BarSeasonDO::getShopId, shopId).le(BarSeasonDO::getStartTime, time)
                .gt(BarSeasonDO::getEndTime, time));
        if (found.size() != 1) throw exception(SEASON_NOT_FOUND);
        return found.get(0);
    }

    public BarSeasonDO getSeason(Long shopId, Long seasonId) {
        BarSeasonDO season = seasonMapper.selectById(seasonId);
        if (season == null || !season.getShopId().equals(shopId)) throw exception(SEASON_NOT_FOUND);
        return season;
    }

    public List<BarSeasonDO> list(Long shopId) {
        shops.requireShop(shopId);
        return seasonMapper.selectList(new LambdaQueryWrapper<BarSeasonDO>()
                .eq(BarSeasonDO::getShopId, shopId).orderByDesc(BarSeasonDO::getStartTime));
    }

    @Transactional
    public void endSeason(Long shopId, Long seasonId) {
        shops.lockShop(shopId);
        BarSeasonDO season = getSeason(shopId, seasonId);
        if (season.getEndTime().isAfter(co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now())) throw exception(SEASON_TIME_INVALID);
        season.setStatus(1);
        seasonMapper.updateById(season);
    }

    public List<BarTierConfigDO> ladder(Long seasonId) {
        return tierMapper.selectList(new LambdaQueryWrapper<BarTierConfigDO>()
                .eq(BarTierConfigDO::getSeasonId, seasonId)
                .orderByAsc(BarTierConfigDO::getThreshold));
    }

    /** 分值所处段位（取 threshold <= score 的最大档） */
    public BarTierConfigDO tierOf(List<BarTierConfigDO> ladder, int score) {
        if (ladder.isEmpty()) throw exception(SEASON_NOT_FOUND);
        return ladder.stream()
                .filter(t -> t.getThreshold() <= score)
                .max(Comparator.comparingInt(BarTierConfigDO::getThreshold))
                .orElse(ladder.get(0));
    }

    public BarRankScoreDO ensureRankScore(Long shopId, Long userId, Long seasonId) {
        BarRankScoreDO row = rankScoreMapper.selectOne(new LambdaQueryWrapper<BarRankScoreDO>()
                .eq(BarRankScoreDO::getShopId, shopId)
                .eq(BarRankScoreDO::getUserId, userId)
                .eq(BarRankScoreDO::getSeasonId, seasonId));
        if (row == null) {
            row = new BarRankScoreDO();
            row.setShopId(shopId);
            row.setUserId(userId);
            row.setSeasonId(seasonId);
            row.setScore(0);
            row.setTierName(null);
            row.setTierThreshold(0);
            row.setScoreReachedTime(co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now());
            rankScoreMapper.insert(row);
        }
        return row;
    }

    /** 累加段位分（原子自增）并返回更新后的行 */
    public BarRankScoreDO addScore(BarRankScoreDO row, int delta) {
        long next = Math.max(0L, (long) row.getScore() + delta);
        if (next > Integer.MAX_VALUE) throw exception(co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT);
        rankScoreMapper.update(null, new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<BarRankScoreDO>()
                .set(BarRankScoreDO::getScore, (int) next)
                .set(next != row.getScore(), BarRankScoreDO::getScoreReachedTime, co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.now())
                .eq(BarRankScoreDO::getId, row.getId()));
        return rankScoreMapper.selectById(row.getId());
    }
}
