package co.yixiang.yshop.module.bar.service.engine;

import java.util.List;

/**
 * 连续任务奖励引擎（纯函数）。
 * 档位对齐上头观察值；"及以上"最后一档沿用至更高值（每营业日按当日所处连续长度发一次）。
 *
 * 假设说明：连续缺席表观察值只有 {4天:-5, 6天及以上:-10/天}，
 * 第 5 天按延续 -5 处理（单调不减，避免惩罚在第 5 天意外归零）。
 */
public final class BarTaskEngine {

    private BarTaskEngine() {
    }

    /** 连续参赛：2/3天+5，4/5天+10，6天及以上每天+15 */
    public static int playReward(int playStreakAfterToday) {
        if (playStreakAfterToday <= 1) {
            return 0;
        }
        if (playStreakAfterToday <= 3) {
            return 5;
        }
        if (playStreakAfterToday <= 5) {
            return 10;
        }
        return 15;
    }

    /** 连续前三：2场+5，3场+10，4场+15，5场+20，6场及以上每场+30（按营业日累计） */
    public static int top3Reward(int top3StreakAfterToday) {
        return switch (top3StreakAfterToday) {
            case 0, 1 -> 0;
            case 2 -> 5;
            case 3 -> 10;
            case 4 -> 15;
            case 5 -> 20;
            default -> 30;
        };
    }

    /** 连续缺席：4天-5（含5天延续），6天及以上每天-10，最低扣至 0 分由服务层钳制 */
    public static int absentPenalty(int absentStreak) {
        if (absentStreak <= 3) {
            return 0;
        }
        if (absentStreak <= 5) {
            return -5;
        }
        return -10;
    }

    /**
     * 从营业日记录（最近在前的有序列表）计算指定标志位的连续长度。
     * @param dayFlags 按营业日倒序排列（最新在前）的布尔标志
     */
    public static int streakOf(List<Boolean> dayFlags) {
        int streak = 0;
        for (Boolean flag : dayFlags) {
            if (Boolean.TRUE.equals(flag)) {
                streak++;
            } else {
                break;
            }
        }
        return streak;
    }
}
