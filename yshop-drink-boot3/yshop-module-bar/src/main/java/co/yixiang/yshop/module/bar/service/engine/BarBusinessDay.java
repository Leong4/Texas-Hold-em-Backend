package co.yixiang.yshop.module.bar.service.engine;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;

/**
 * 营业日历：一个营业日 = 当日切分点（默认 10:00）→ 次日切分点前。
 * 一切分值/统计归属按事件发生时间所在营业日（对齐上头规则：跨日结算仍归开局日）。
 * 内测 #012：切分点后台可配（infra_config 键 bar.business-day.cutoff-hour，默认 10），
 * 即次日 10:00 前的事件归入前一营业日；改配置不改代码，历史榜单不重算（biz_date 落库后不变）。
 */
public final class BarBusinessDay {

    /** 营业日切分点小时的 infra_config 键。 */
    public static final String CUTOFF_HOUR_KEY = "bar.business-day.cutoff-hour";
    /** 默认切分点：次日 10:00 前算前一营业日（店主已确认口径）。 */
    public static final int DEFAULT_CUTOFF_HOUR = 10;
    /** 默认周起始日：周日（内测 #012 口径）；#022/#023 起可配。 */
    public static final int DEFAULT_WEEK_START_DAY = 0;

    private static volatile int cutoffHour = DEFAULT_CUTOFF_HOUR;

    private BarBusinessDay() {
    }

    /** Business clocks remain consistent even when the host JVM uses UTC. */
    public static LocalDateTime now() { return LocalDateTime.now(ZoneId.of("Asia/Shanghai")); }

    /** 当前生效的营业日切分点（小时）。 */
    public static int cutoffHour() { return cutoffHour; }

    /** 后台配置更新入口（仅接受 0-23；非法值忽略并保持原值）。 */
    public static void setCutoffHour(Integer hour) {
        if (hour != null && hour >= 0 && hour <= 23) {
            cutoffHour = hour;
        }
    }

    /** 切分点前（hour < cutoff）归前一营业日，其余归当天；切分点 0 等价自然日。 */
    public static LocalDate bizDateOf(LocalDateTime time, int cutoff) {
        return time.toLocalDate().minusDays(time.getHour() < cutoff ? 1 : 0);
    }

    public static LocalDate bizDateOf(LocalDateTime time) {
        return bizDateOf(time, cutoffHour);
    }

    /** 营业日 D 的开始时刻（D 日切分点整点） */
    public static LocalDateTime bizStartOf(LocalDate bizDate) {
        return bizDate.atTime(cutoffHour, 0);
    }

    /**
     * 赛季日锚点：赛季起止本轮固定北京时间 12:00（内测 #012 已确认），
     * 与营业日切分点解耦——赛季归属探测一律用该锚点，不随切分点配置漂移。
     */
    public static LocalDateTime seasonDayStartOf(LocalDate bizDate) {
        return bizDate.atTime(12, 0);
    }

    /** 赛季边界专用口径：按 12:00 切日计算归属日（赛季起止固定 12:00，内部日数核算不随切分点漂移）。 */
    public static LocalDate seasonBizDateOf(LocalDateTime time) {
        return bizDateOf(time, 12);
    }

    /**
     * 周榜窗口 [本周日, 下周日)：按营业日归属的日历周（周日为一周首日，内测 #012 已确认）。
     * 返回 [start, endExclusive)。
     */
    public static LocalDate[] weekWindowOf(LocalDate bizDate) {
        return weekWindowOf(bizDate, DEFAULT_WEEK_START_DAY);
    }

    /**
     * 周榜窗口 [本周起始日, 起始日+7)：周起始日可配（#022/#023：0=周日…6=周六，默认周日）。
     */
    public static LocalDate[] weekWindowOf(LocalDate bizDate, int weekStartDay) {
        DayOfWeek firstDay = weekStartDay == 0 ? DayOfWeek.SUNDAY : DayOfWeek.of(weekStartDay);
        LocalDate start = bizDate.minusDays((bizDate.getDayOfWeek().getValue() + 7 - firstDay.getValue()) % 7);
        return new LocalDate[]{start, start.plusDays(7)};
    }

    /** 月榜窗口 [自然月 1 日, 次月 1 日)：营业日按归属日落入自然月。 */
    public static LocalDate[] monthWindowOf(LocalDate bizDate) {
        LocalDate start = bizDate.withDayOfMonth(1);
        return new LocalDate[]{start, start.plusMonths(1)};
    }

    /** 年榜窗口 [自然年 1 月 1 日, 次年 1 月 1 日)：营业日按归属日落入自然年。 */
    public static LocalDate[] yearWindowOf(LocalDate bizDate) {
        LocalDate start = bizDate.withDayOfYear(1);
        return new LocalDate[]{start, start.plusYears(1)};
    }
}
