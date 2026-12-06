package co.yixiang.yshop.module.bar.service.engine;

import java.util.List;

/**
 * 赛事结算计分引擎（纯函数，无状态）。
 * 规则：上桌分、Rebuy 分、名次分可叠加；未配置项不计分；
 * 开局时的规则快照对整场比赛生效。
 */
public final class BarScoreEngine {

    private BarScoreEngine() {
    }

    /** 计分规则快照（开局时冻结） */
    public record RuleSnap(String formatCode, int seatPoint, int rebuyPoint,
                           int firstPoint, int secondPoint, int thirdPoint, int firstWinPoint) {
        public static RuleSnap of(int seat, int rebuy, int first, int second, int third, int firstWin) {
            return new RuleSnap("SNAP", seat, rebuy, first, second, third, firstWin);
        }
    }

    /** 单人比赛成绩：名次可为 null（未进前三） */
    public record UserResult(Long userId, int seatCount, int rebuyCount, Integer rank) {
    }

    /** 单人结算得分（不含每日首胜与连续任务，那些由服务层结合营业日统计计算） */
    public record SettlePart(Long userId, int seatPoints, int rebuyPoints, int rankPoints,
                             int total, boolean top3) {
    }

    public static SettlePart settle(RuleSnap rule, UserResult result) {
        int seat = result.seatCount() > 0 ? rule.seatPoint() : 0;
        int rebuy = result.rebuyCount() > 0 ? rule.rebuyPoint() : 0;
        int rank = rankPoints(rule, result.rank());
        boolean top3 = result.rank() != null && result.rank() >= 1 && result.rank() <= 3;
        return new SettlePart(result.userId(), seat, rebuy, rank, seat + rebuy + rank, top3);
    }

    private static int rankPoints(RuleSnap rule, Integer rank) {
        if (rank == null) {
            return 0;
        }
        return switch (rank) {
            case 1 -> rule.firstPoint();
            case 2 -> rule.secondPoint();
            case 3 -> rule.thirdPoint();
            default -> 0;
        };
    }

    /** 从规则行构造快照（服务层 JSON 序列化后存入赛事 rule_snapshot） */
    public static String snapshotFieldList() {
        return List.of("formatCode", "seatPoint", "rebuyPoint", "firstPoint",
                "secondPoint", "thirdPoint", "firstWinPoint").toString();
    }
}
