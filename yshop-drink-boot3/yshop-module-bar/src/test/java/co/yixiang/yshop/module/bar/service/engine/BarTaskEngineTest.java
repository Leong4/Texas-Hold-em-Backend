package co.yixiang.yshop.module.bar.service.engine;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 连续任务奖励单测：档位对齐上头观察值。
 */
class BarTaskEngineTest {

    @Test
    void playRewardTiers() {
        assertEquals(0, BarTaskEngine.playReward(0));
        assertEquals(0, BarTaskEngine.playReward(1));
        assertEquals(5, BarTaskEngine.playReward(2));
        assertEquals(5, BarTaskEngine.playReward(3));
        assertEquals(10, BarTaskEngine.playReward(4));
        assertEquals(10, BarTaskEngine.playReward(5));
        assertEquals(15, BarTaskEngine.playReward(6));
        assertEquals(15, BarTaskEngine.playReward(9));
    }

    @Test
    void top3RewardTiers() {
        assertEquals(0, BarTaskEngine.top3Reward(1));
        assertEquals(5, BarTaskEngine.top3Reward(2));
        assertEquals(10, BarTaskEngine.top3Reward(3));
        assertEquals(15, BarTaskEngine.top3Reward(4));
        assertEquals(20, BarTaskEngine.top3Reward(5));
        assertEquals(30, BarTaskEngine.top3Reward(6));
        assertEquals(30, BarTaskEngine.top3Reward(12));
    }

    @Test
    void absentPenaltyTiers() {
        assertEquals(0, BarTaskEngine.absentPenalty(3));
        assertEquals(-5, BarTaskEngine.absentPenalty(4));
        assertEquals(-5, BarTaskEngine.absentPenalty(5));
        assertEquals(-10, BarTaskEngine.absentPenalty(6));
        assertEquals(-10, BarTaskEngine.absentPenalty(20));
    }

    @Test
    void streakCountsConsecutiveFromHead() {
        assertEquals(3, BarTaskEngine.streakOf(List.of(true, true, true, false, true)));
        assertEquals(0, BarTaskEngine.streakOf(List.of(false, true, true)));
        assertEquals(2, BarTaskEngine.streakOf(List.of(true, true)));
        assertEquals(0, BarTaskEngine.streakOf(List.of()));
    }
}
