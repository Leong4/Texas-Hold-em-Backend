package co.yixiang.yshop.module.bar.service.engine;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * #022/#023 周期解析器边界单测：
 * 周榜（周日首日，[起, 止)）、月榜（自然月）、年榜（自然年）、跨年周、展示文案、起止时刻（切分点）。
 */
class BarRankPeriodTest {

    @Test
    void weekWindowAlignsToSundayAndDisplayTextMatchesGoalExample() {
        // 2026-11-15 为周日：窗口 [11-15, 11-22)，文案「2026-11-15 至 2026-11-21」
        BarRankPeriod period = BarRankPeriod.weekOf(LocalDate.of(2026, 11, 15), 0, false);
        assertEquals(LocalDate.of(2026, 11, 15), period.getStartDate());
        assertEquals(LocalDate.of(2026, 11, 22), period.getEndDateExcl());
        assertEquals("2026-11-15 至 2026-11-21", period.displayText());
        assertTrue(period.getKey().startsWith("2026-W"));
    }

    @Test
    void weekWindowForMidWeekDateSnapsBackToSunday() {
        // 2026-11-17（周二）→ 本周起始日 2026-11-15（周日）
        BarRankPeriod period = BarRankPeriod.weekOf(LocalDate.of(2026, 11, 17), 0, true);
        assertEquals(LocalDate.of(2026, 11, 15), period.getStartDate());
        assertEquals(LocalDate.of(2026, 11, 22), period.getEndDateExcl());
        assertTrue(period.isCurrent());
    }

    @Test
    void weekWindowCrossesYearBoundary() {
        // 2027-01-01（周五，周日首日历）→ 本周起始日 2026-12-27（周日），止 2027-01-03
        BarRankPeriod period = BarRankPeriod.weekOf(LocalDate.of(2027, 1, 1), 0, false);
        assertEquals(LocalDate.of(2026, 12, 27), period.getStartDate());
        assertEquals(LocalDate.of(2027, 1, 3), period.getEndDateExcl());
    }

    @Test
    void weekStartDayConfigurableMonday() {
        // 周起始日=周一（1）：2026-11-17（周二）→ 本周起始日 2026-11-16（周一）
        BarRankPeriod period = BarRankPeriod.weekOf(LocalDate.of(2026, 11, 17), 1, false);
        assertEquals(LocalDate.of(2026, 11, 16), period.getStartDate());
        assertEquals(LocalDate.of(2026, 11, 23), period.getEndDateExcl());
    }

    @Test
    void monthWindowIsNaturalMonthLeftClosedRightOpen() {
        BarRankPeriod period = BarRankPeriod.monthOf(LocalDate.of(2026, 11, 17), false);
        assertEquals("2026-11", period.getKey());
        assertEquals(LocalDate.of(2026, 11, 1), period.getStartDate());
        assertEquals(LocalDate.of(2026, 12, 1), period.getEndDateExcl());
        assertEquals("2026-11", period.displayText());
    }

    @Test
    void monthWindowCrossesYearBoundaryOnDecember() {
        BarRankPeriod period = BarRankPeriod.monthOf(LocalDate.of(2026, 12, 31), false);
        assertEquals("2026-12", period.getKey());
        assertEquals(LocalDate.of(2026, 12, 1), period.getStartDate());
        assertEquals(LocalDate.of(2027, 1, 1), period.getEndDateExcl());
    }

    @Test
    void yearWindowIsNaturalYear() {
        BarRankPeriod period = BarRankPeriod.yearOf(LocalDate.of(2026, 11, 17), false);
        assertEquals("2026", period.getKey());
        assertEquals(LocalDate.of(2026, 1, 1), period.getStartDate());
        assertEquals(LocalDate.of(2027, 1, 1), period.getEndDateExcl());
        assertEquals("2026 年", period.displayText());
    }

    @Test
    void totalHasNoWindowAndUsesFixedDisplay() {
        BarRankPeriod period = BarRankPeriod.totalOf(true);
        assertEquals("total", period.getKey());
        assertEquals(null, period.getStartDate());
        assertEquals("全部历史", period.displayText());
        assertTrue(period.isCurrent());
    }

    @Test
    void windowDateTimesFollowBusinessDayCutoff() {
        // 切分点 10：起始日 00:00 口径的营业日 10:00 起，止 = 结束日切分点整点（左闭右开）
        BarRankPeriod period = BarRankPeriod.weekOf(LocalDate.of(2026, 11, 15), 0, false);
        assertEquals("2026-11-15T10:00", period.startDateTime(10).toString());
        assertEquals("2026-11-22T10:00", period.endDateTimeExcl(10).toString());
    }
}
