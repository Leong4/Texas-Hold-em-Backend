package co.yixiang.yshop.module.bar.service.engine;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 营业日历单测：切分点切日（内测 #012 默认 10 点，可配）与榜单日历窗口。
 */
class BarBusinessDayTest {

    @Test
    void beforeCutoffBelongsToPreviousBizDay() {
        // 默认切分点 10：09:59:59 属于前一营业日
        LocalDateTime t = LocalDateTime.of(2026, 10, 12, 9, 59, 59);
        assertEquals(LocalDate.of(2026, 10, 11), BarBusinessDay.bizDateOf(t));
    }

    @Test
    void cutoffStartsNewBizDay() {
        LocalDateTime t = LocalDateTime.of(2026, 10, 12, 10, 0, 0);
        assertEquals(LocalDate.of(2026, 10, 12), BarBusinessDay.bizDateOf(t));
    }

    @Test
    void earlyMorningBelongsToPreviousDay() {
        LocalDateTime t = LocalDateTime.of(2026, 10, 13, 2, 0, 0);
        assertEquals(LocalDate.of(2026, 10, 12), BarBusinessDay.bizDateOf(t));
    }

    @Test
    void explicitCutoffKeepsLegacyNoonSemantics() {
        // 后台可配：cutoff=12 时恢复旧 12 点切日口径（历史数据归属不变）
        LocalDateTime t = LocalDateTime.of(2026, 10, 12, 11, 59, 59);
        assertEquals(LocalDate.of(2026, 10, 11), BarBusinessDay.bizDateOf(t, 12));
        assertEquals(LocalDate.of(2026, 10, 12), BarBusinessDay.bizDateOf(t, 10));
        assertEquals(LocalDate.of(2026, 10, 12), BarBusinessDay.bizDateOf(t, 0));
    }

    @Test
    void setCutoffRejectsInvalidValues() {
        BarBusinessDay.setCutoffHour(25);
        assertEquals(10, BarBusinessDay.cutoffHour());
        BarBusinessDay.setCutoffHour(null);
        assertEquals(10, BarBusinessDay.cutoffHour());
        BarBusinessDay.setCutoffHour(7);
        assertEquals(7, BarBusinessDay.cutoffHour());
        BarBusinessDay.setCutoffHour(BarBusinessDay.DEFAULT_CUTOFF_HOUR);
    }

    @Test
    void weekWindowIsSundayToNextSunday() {
        // 2026-10-14 是周三：窗口应为 [10-11(周日), 10-18(下周日))
        LocalDate wed = LocalDate.of(2026, 10, 14);
        assertArrayEquals(new LocalDate[]{LocalDate.of(2026, 10, 11), LocalDate.of(2026, 10, 18)},
                BarBusinessDay.weekWindowOf(wed));
        // 周日本身：[本周日, 下周日)
        assertArrayEquals(new LocalDate[]{LocalDate.of(2026, 10, 11), LocalDate.of(2026, 10, 18)},
                BarBusinessDay.weekWindowOf(LocalDate.of(2026, 10, 11)));
        // 周六：仍在同一窗口
        assertArrayEquals(new LocalDate[]{LocalDate.of(2026, 10, 11), LocalDate.of(2026, 10, 18)},
                BarBusinessDay.weekWindowOf(LocalDate.of(2026, 10, 17)));
    }

    @Test
    void monthWindowIsNaturalMonth() {
        assertArrayEquals(new LocalDate[]{LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)},
                BarBusinessDay.monthWindowOf(LocalDate.of(2026, 10, 14)));
        assertArrayEquals(new LocalDate[]{LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1)},
                BarBusinessDay.monthWindowOf(LocalDate.of(2026, 12, 31)));
    }

    @Test
    void yearWindowIsNaturalYear() {
        assertArrayEquals(new LocalDate[]{LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1)},
                BarBusinessDay.yearWindowOf(LocalDate.of(2026, 10, 14)));
    }

    @Test
    void bizStartOfUsesConfiguredCutoff() {
        assertEquals(LocalDateTime.of(2026, 10, 12, 10, 0), BarBusinessDay.bizStartOf(LocalDate.of(2026, 10, 12)));
    }
}
