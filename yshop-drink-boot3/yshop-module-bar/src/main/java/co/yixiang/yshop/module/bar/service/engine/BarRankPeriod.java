package co.yixiang.yshop.module.bar.service.engine;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.WeekFields;
import java.util.Locale;

/**
 * #022/#023 v3 排行榜周期解析：全系统**唯一**的周期口径来源。
 *
 * 输入：周期类型（week/month/year/total）+ 目标营业日 + 配置（周起始日 / 年榜开关 / 营业日切分点）。
 * 输出：周期类型、周期标识（如 2026-W46 / 2026-11 / 2026 / total）、营业日窗口 [起, 止)、
 *       展示文案（如「2026-11-15 至 2026-11-21」）、是否当前周期。
 *
 * 归属规则：一切按**经营日**（biz_date）归属，营业日切分点沿用 bar.business-day.cutoff-hour（默认次日 10:00 前
 * 归前一营业日）；区间一律左闭右开 [起, 止)；时区统一北京时间（BarBusinessDay.now()）。
 * 规则只影响新周期：biz_date 落库后不变，历史窗口由 biz_date 重新聚合但归属日不变。
 */
public final class BarRankPeriod {

    public static final String TYPE_WEEK = "week";
    public static final String TYPE_MONTH = "month";
    public static final String TYPE_YEAR = "year";
    public static final String TYPE_TOTAL = "total";

    private final String type;
    /** 周期标识：周=2026-W46；月=2026-11；年=2026；总=total。 */
    private final String key;
    /** 营业日窗口 [startDate, endDateExcl)；total 为 null（全部历史，走赛季累计）。 */
    private final LocalDate startDate;
    private final LocalDate endDateExcl;
    private final boolean current;

    private BarRankPeriod(String type, String key, LocalDate startDate, LocalDate endDateExcl, boolean current) {
        this.type = type;
        this.key = key;
        this.startDate = startDate;
        this.endDateExcl = endDateExcl;
        this.current = current;
    }

    public static BarRankPeriod total(boolean current) {
        return new BarRankPeriod(TYPE_TOTAL, TYPE_TOTAL, null, null, current);
    }

    /** 周榜：窗口与标识统一由 BarBusinessDay 提供（唯一实现）；标识=2026-W46（按周起始日与 4 天最小周）。 */
    public static BarRankPeriod weekOf(LocalDate targetBizDate, int weekStartDay, boolean current) {
        LocalDate[] window = BarBusinessDay.weekWindowOf(targetBizDate, weekStartDay);
        DayOfWeek firstDay = weekStartDay == 0 ? DayOfWeek.SUNDAY : DayOfWeek.of(weekStartDay);
        WeekFields fields = WeekFields.of(firstDay, 4);
        int weekNo = targetBizDate.get(fields.weekOfWeekBasedYear());
        int weekYear = targetBizDate.get(fields.weekBasedYear());
        return new BarRankPeriod(TYPE_WEEK, weekYear + "-W" + weekNo, window[0], window[1], current);
    }

    /** 月榜：窗口统一由 BarBusinessDay 提供；标识=2026-11。 */
    public static BarRankPeriod monthOf(LocalDate targetBizDate, boolean current) {
        LocalDate[] window = BarBusinessDay.monthWindowOf(targetBizDate);
        return new BarRankPeriod(TYPE_MONTH, String.format("%d-%02d",
                targetBizDate.getYear(), targetBizDate.getMonthValue()), window[0], window[1], current);
    }

    /** 年榜：窗口统一由 BarBusinessDay 提供；标识=2026。 */
    public static BarRankPeriod yearOf(LocalDate targetBizDate, boolean current) {
        LocalDate[] window = BarBusinessDay.yearWindowOf(targetBizDate);
        return new BarRankPeriod(TYPE_YEAR, String.valueOf(targetBizDate.getYear()), window[0], window[1], current);
    }

    /** 总榜：全部历史（当前赛季累计口径），无日期窗口。 */
    public static BarRankPeriod totalOf(boolean current) {
        return total(current);
    }

    public String getType() { return type; }
    public String getKey() { return key; }
    public LocalDate getStartDate() { return startDate; }
    public LocalDate getEndDateExcl() { return endDateExcl; }
    public boolean isCurrent() { return current; }

    /** 营业日窗口起始时刻（起始日切分点整点）。 */
    public LocalDateTime startDateTime(int cutoffHour) {
        return startDate == null ? null : BarBusinessDay.bizStartOf(startDate);
    }

    /** 营业日窗口结束时刻（Exclusive：结束日切分点整点，左闭右开）。 */
    public LocalDateTime endDateTimeExcl(int cutoffHour) {
        return endDateExcl == null ? null : BarBusinessDay.bizStartOf(endDateExcl);
    }

    /** 展示文案：周=「起 至 止(含)」；月=「YYYY-MM」；年=「YYYY 年」；总=「全部历史」。 */
    public String displayText() {
        return switch (type) {
            case TYPE_WEEK -> startDate + " 至 " + endDateExcl.minusDays(1);
            case TYPE_MONTH -> key;
            case TYPE_YEAR -> key + " 年";
            default -> "全部历史";
        };
    }
}
