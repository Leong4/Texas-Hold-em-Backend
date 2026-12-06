package co.yixiang.yshop.module.bar.service.job;

import co.yixiang.yshop.module.bar.dal.dataobject.BarSeasonDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarDayCloseMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarShopMapper;
import co.yixiang.yshop.module.bar.service.BarScoreService;
import co.yixiang.yshop.module.bar.service.BarSeasonService;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 连续缺席日结执行器：把缺席日结从各店赛季最后一个已封账日的次日起逐日补到目标日（含）。
 * 幂等：同日重放返回 0、封账回执防重；断档自动补齐；顺序守卫由服务层负责。
 * 调度（开/关/时间）由 {@link BarDailyCloseScheduler} 运行时管理，本类只含业务。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BarDailyCloseJob {

    private static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    private final BarShopMapper shopMapper;
    private final BarSeasonService seasonService;
    private final BarScoreService scoreService;
    private final BarDayCloseMapper dayCloseMapper;

    /**
     * 对所有营业中门店，把缺席日结从各自赛季最后一个已封账日的次日起逐日补到 target（含）。
     * 单店失败不影响其他门店。@return 本次新封账的营业日天数合计（非罚分数）
     */
    public int runOnce(LocalDate target) {
        if (target == null) {
            return 0;
        }
        LocalDate latestClosedDay = BarBusinessDay.bizDateOf(LocalDateTime.now(BUSINESS_ZONE)).minusDays(1);
        LocalDate effectiveTarget = target.isBefore(latestClosedDay) ? target : latestClosedDay;
        int daysClosed = 0;
        for (Map<String, Object> shop : shopMapper.activeList()) {
            long shopId = ((Number) shop.get("id")).longValue();
            List<BarSeasonDO> seasons;
            try {
                seasons = seasonService.list(shopId).stream()
                        .filter(season -> season.getStartTime() != null && season.getEndTime() != null
                                && !season.getStartTime().isAfter(LocalDateTime.now(BUSINESS_ZONE)))
                        .sorted(Comparator.comparing(BarSeasonDO::getStartTime))
                        .toList();
            } catch (Exception e) {
                continue; // 无法读取赛季的门店直接跳过
            }
            for (BarSeasonDO season : seasons) {
                try {
                    List<LocalDate> closedDays = dayCloseMapper.list(shopId, season.getId());
                    LocalDate firstSeasonDay = BarBusinessDay.seasonBizDateOf(season.getStartTime());
                    LocalDate lastSeasonDay = BarBusinessDay.seasonBizDateOf(season.getEndTime().minusNanos(1));
                    LocalDate seasonTarget = effectiveTarget.isBefore(lastSeasonDay)
                            ? effectiveTarget : lastSeasonDay;
                    if (seasonTarget.isBefore(firstSeasonDay)) {
                        continue;
                    }
                    LocalDate cursor = closedDays.isEmpty()
                            ? firstSeasonDay
                            : closedDays.get(closedDays.size() - 1).plusDays(1);
                    while (!cursor.isAfter(seasonTarget)) {
                        scoreService.dailyAbsentSettle(shopId, cursor);
                        daysClosed++;
                        cursor = cursor.plusDays(1);
                    }
                } catch (Exception e) {
                    // 单个赛季断档、乱序等业务守卫触发时停止该赛季补账并留痕，等待人工核验
                    log.error("[barDailyCloseJob][shop({}) season({}) 补账至 {} 失败，等待人工核验]",
                            shopId, season.getId(), effectiveTarget, e);
                }
            }
        }
        return daysClosed;
    }
}
