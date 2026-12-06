package co.yixiang.yshop.module.bar.service.engine;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 赛制结算计分引擎单测：对齐上头记分表观察值。
 */
class BarScoreEngineTest {

    private static final BarScoreEngine.RuleSnap PLATINUM =
            BarScoreEngine.RuleSnap.of(1, 1, 15, 10, 5, 5);

    @Test
    void championGetsSeatRebuyAndFirst() {
        BarScoreEngine.SettlePart p = BarScoreEngine.settle(PLATINUM,
                new BarScoreEngine.UserResult(1L, 1, 1, 1));
        assertEquals(1, p.seatPoints());
        assertEquals(1, p.rebuyPoints());
        assertEquals(15, p.rankPoints());
        assertEquals(17, p.total());
        assertTrue(p.top3());
    }

    @Test
    void secondAndThirdPlace() {
        assertEquals(10 + 1, BarScoreEngine.settle(PLATINUM,
                new BarScoreEngine.UserResult(2L, 1, 0, 2)).total());
        assertEquals(5, BarScoreEngine.settle(PLATINUM,
                new BarScoreEngine.UserResult(3L, 0, 0, 3)).total());
    }

    @Test
    void noRankNoSeatNoPoints() {
        BarScoreEngine.SettlePart p = BarScoreEngine.settle(PLATINUM,
                new BarScoreEngine.UserResult(4L, 0, 0, null));
        assertEquals(0, p.total());
        assertFalse(p.top3());
    }

    @Test
    void rankOutOfRangeScoresZero() {
        assertEquals(1, BarScoreEngine.settle(PLATINUM,
                new BarScoreEngine.UserResult(5L, 1, 0, 7)).total());
    }

    @Test
    void leagueFreeEntryHasNoRankPoints() {
        BarScoreEngine.RuleSnap league = BarScoreEngine.RuleSnap.of(1, 1, 0, 0, 0, 0);
        assertEquals(2, BarScoreEngine.settle(league,
                new BarScoreEngine.UserResult(6L, 1, 1, 1)).total());
    }

    @Test
    void kingMatchScaling() {
        BarScoreEngine.RuleSnap king = BarScoreEngine.RuleSnap.of(3, 3, 45, 30, 15, 15);
        assertEquals(45 + 3 + 3, BarScoreEngine.settle(king,
                new BarScoreEngine.UserResult(7L, 1, 1, 1)).total());
    }
}
