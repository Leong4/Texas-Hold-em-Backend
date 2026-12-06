package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.dataobject.BarDealerDutyDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarRewardRuleDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarRoundPlayerDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarScoreFlowDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarStaffBindingDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarRewardRuleMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarRoundPlayerMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarScoreFlowMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarStaffBindingMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarTournamentMapper;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

/**
 * 工作人员结算发奖与店长审批（B2b）。
 * 决策口径（docs/DEALER_DECISIONS_20261101.md）：
 * - #1 结束即输 1/2/3 名：ranks 恰好 3 条且 userId/rank 互不相同；
 * - #9 工作人员可参玩 × #8 防舞弊调和：工作人员绑定会员出现在名次中 → 不直接结算，
 *   draft（ranks JSON + dealer 标记 + 提交时间）写入 tournament.result_json 且局保持进行中，
 *   由店长（bar:tournament:write）审批后落分，审批拒绝则清 draft；
 * - 直接结算 = 组装全部 round_player（ranked 给名次，其余 rank=null，seatCount=1，rebuyCount=0）
 *   → BarScoreService.settle（同引擎同榜）→ 按 bar_reward_rule 自动发奖（REWARD，requestId 幂等）；
 * - 结算与发奖同事务，发奖失败整体回滚；无奖励规则 = 只记积分不发奖（合法空态）。
 */
@Service
@RequiredArgsConstructor
public class BarDealerSettleService {

    /** result_json 中结算草稿的 kind 标记（区别于结算后 settle 引擎写入的名次数组） */
    public static final String DRAFT_KIND = "DEALER_SETTLE_DRAFT";
    /** 奖励发放资产流水 biz_type */
    public static final String BIZ_REWARD = "REWARD";

    private final BarShopService shops;
    private final BarTournamentMapper tournaments;
    private final BarRoundPlayerMapper roundPlayers;
    private final BarStaffBindingMapper bindings;
    private final BarDealerService dealer;
    private final BarRewardRuleMapper rewardRules;
    private final BarScoreFlowMapper scoreFlows;
    private final BarScoreService scores;
    private final BarAssetService assets;
    private final BarTournamentEventService tournamentEvents;
    private final ObjectMapper objectMapper;

    // ---------------- VO ----------------

    /** 名次条目（app 提交体 / 审批草稿共用） */
    public record RankEntry(Long userId, Integer rank) {}

    public record RewardLineVO(int rank, String assetType, Long itemId, Long amount, Long afterQty) {}

    public record PlayerResultVO(Long userId, Integer rank, long scoreDelta, List<RewardLineVO> rewards) {}

    public record SettleResultVO(Long tournamentId, int playerCount, long totalPoints, List<PlayerResultVO> players) {}

    /** 提交结果：pendingApproval=true 表示已存草稿待店长审批（控制器转为明确错误码） */
    public record SubmitVO(boolean pendingApproval, SettleResultVO result) {}

    /** result_json 草稿结构 */
    record DraftVO(String kind, List<RankEntry> ranks, Long dealerUserId, Long dealerDutyId, String submittedAt) {}

    // ---------------- 工作人员提交 ----------------

    /**
     * 工作人员提交名次。校验链：在岗于该局桌 → 局进行中且绑定该桌 → ranks 恰好 3 条互不相同
     * → ranked 用户均在局内。工作人员绑定会员在名次中 → 存草稿返回 pending（决策#8×#9调和）；
     * 否则同事务直接结算+发奖。pending 场景由调用方转为 DEALER_SETTLE_PENDING_APPROVAL 错误码
     * （草稿已在独立提交的事务中落库，不会被错误回滚）。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public SubmitVO submit(Long dealerUserId, Long tournamentId, List<RankEntry> ranks) {
        if (tournamentId == null || tournamentId <= 0) throw exception(INVALID_ARGUMENT);
        requireValidRanks(ranks);
        BarTournamentDO round = tournaments.selectById(tournamentId);
        if (round == null) throw exception(TOURNAMENT_NOT_FOUND);
        BarDealerDutyDO duty = dealer.lockAuthorizedDuty(dealerUserId, round.getTableId());
        if (!Objects.equals(duty.getShopId(), round.getShopId())) throw exception(DEALER_NOT_ON_DUTY_TABLE);
        // 门店锁内重读：串行化与店长 approve/reject、管理端 settle 的竞态
        BarTournamentDO locked = lockedRound(tournamentId);
        if (!Integer.valueOf(1).equals(locked.getStatus())) throw exception(TOURNAMENT_STATUS_INVALID);
        if (!Objects.equals(locked.getShopId(), duty.getShopId())
                || !Objects.equals(locked.getTableId(), duty.getTableId())) throw exception(DEALER_NOT_ON_DUTY_TABLE);

        Map<Long, Integer> rankMap = rankMap(ranks);
        requireRankedInRound(locked, rankMap);

        DraftVO existingDraft = parseDraft(locked.getResultJson());
        if (existingDraft != null) {
            requireValidRanks(existingDraft.ranks());
            if (rankMap(existingDraft.ranks()).equals(rankMap)) return new SubmitVO(true, null);
            throw exception(DEALER_SETTLE_REVISION_CONFLICT);
        }

        // 审批按当前 duty 身份判定；启用绑定计数只保留原有的其他工作人员参赛审批行为。
        boolean dealerInRanks = rankMap.containsKey(duty.getUserId()) || bindings.selectCount(new LambdaQueryWrapper<BarStaffBindingDO>()
                .eq(BarStaffBindingDO::getShopId, locked.getShopId())
                .in(BarStaffBindingDO::getUserId, rankMap.keySet())
                .eq(BarStaffBindingDO::getRoleType, "DEALER")
                .eq(BarStaffBindingDO::getStatus, 0)) > 0;
        if (dealerInRanks) {
            DraftVO draft = new DraftVO(DRAFT_KIND, ranks, dealerUserId, duty.getId(),
                    BarBusinessDay.now().withNano(0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
            tournamentEvents.recordSubmission(locked, draft, dealerUserId);
            writeDraft(locked, draft);
            return new SubmitVO(true, null);
        }
        return new SubmitVO(false, settleDirect(locked, rankMap));
    }

    // ---------------- 店长审批 ----------------

    /**
     * 店长审批通过（权限 bar:tournament:write 由控制器校验）：读取 result_json 草稿，
     * 走同一直接结算路径；settle 引擎成功后以最终名次覆写 result_json（draft 标记随之清除）。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public SettleResultVO approve(Long adminUserId, Long tournamentId, String revision) {
        if (adminUserId == null || adminUserId <= 0 || tournamentId == null || tournamentId <= 0
                || revision == null || revision.isBlank() || revision.length() > 96) {
            throw exception(INVALID_ARGUMENT);
        }
        BarTournamentDO round = tournaments.selectById(tournamentId);
        if (round == null) throw exception(TOURNAMENT_NOT_FOUND);
        shops.lockShop(round.getShopId());
        BarTournamentDO locked = lockedRound(tournamentId);
        if (!Integer.valueOf(1).equals(locked.getStatus())) throw exception(TOURNAMENT_STATUS_INVALID);
        DraftVO draft = parseDraft(locked.getResultJson());
        if (draft == null || draft.ranks() == null) throw exception(DEALER_SETTLE_DRAFT_NOT_FOUND);
        String currentRevision = tournamentEvents.revisionForDraft(tournamentId, draft);
        if (!Objects.equals(currentRevision, revision)) throw exception(DEALER_SETTLE_REVISION_CONFLICT);
        requireValidRanks(draft.ranks());
        Map<Long, Integer> rankMap = rankMap(draft.ranks());
        requireRankedInRound(locked, rankMap);
        SettleResultVO result = settleDirect(locked, rankMap);
        tournamentEvents.recordDecision(locked, BarTournamentEventService.APPROVED,
                adminUserId, currentRevision, draft);
        return result;
    }

    /** 店长驳回：清 draft，局保持进行中（工作人员可重新提交或修正名次）。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void reject(Long adminUserId, Long tournamentId, String revision) {
        if (adminUserId == null || adminUserId <= 0 || tournamentId == null || tournamentId <= 0
                || revision == null || revision.isBlank() || revision.length() > 96) {
            throw exception(INVALID_ARGUMENT);
        }
        BarTournamentDO round = tournaments.selectById(tournamentId);
        if (round == null) throw exception(TOURNAMENT_NOT_FOUND);
        shops.lockShop(round.getShopId());
        BarTournamentDO locked = lockedRound(tournamentId);
        if (!Integer.valueOf(1).equals(locked.getStatus())) throw exception(TOURNAMENT_STATUS_INVALID);
        DraftVO draft = parseDraft(locked.getResultJson());
        if (draft == null) throw exception(DEALER_SETTLE_DRAFT_NOT_FOUND);
        String currentRevision = tournamentEvents.revisionForDraft(tournamentId, draft);
        if (!Objects.equals(currentRevision, revision)) throw exception(DEALER_SETTLE_REVISION_CONFLICT);
        tournamentEvents.recordDecision(locked, BarTournamentEventService.REJECTED,
                adminUserId, currentRevision, draft);
        // updateById 对 null 字段不更新，清空必须显式 set
        int changed = tournaments.update(null, new LambdaUpdateWrapper<BarTournamentDO>()
                .eq(BarTournamentDO::getId, tournamentId)
                .eq(BarTournamentDO::getStatus, 1)
                .eq(BarTournamentDO::getResultJson, locked.getResultJson())
                .set(BarTournamentDO::getResultJson, null));
        if (changed != 1) throw exception(DEALER_SETTLE_REVISION_CONFLICT);
    }

    /** Attach the current server-side review revision to existing admin list/detail responses. */
    public void populateApprovalInfo(BarTournamentDO round) {
        tournamentEvents.populateAdminReview(round);
    }

    // ---------------- 直接结算 + 自动发奖（submit 直通 / approve 共用） ----------------

    /**
     * 直接结算路径（调用方已持门店锁且校验过 status=1）：
     * 全部 round_player → SettleItem（ranked 给名次，其余 null，seatCount=1，rebuyCount=0）
     * → BarScoreService.settle（同引擎，status=2，result_json 落名次）→ 按 bar_reward_rule 发奖。
     * settle 与发奖同事务；发奖失败整体回滚（积分与局状态一并回退）。
     */
    private SettleResultVO settleDirect(BarTournamentDO round, Map<Long, Integer> rankMap) {
        List<BarRoundPlayerDO> players = roundPlayers.selectList(new LambdaQueryWrapper<BarRoundPlayerDO>()
                .eq(BarRoundPlayerDO::getTournamentId, round.getId()));
        if (players.isEmpty()) throw exception(TOURNAMENT_SETTLE_EMPTY);
        List<BarScoreService.SettleItem> items = players.stream()
                .map(p -> new BarScoreService.SettleItem(p.getUserId(), 1, 0, rankMap.get(p.getUserId())))
                .toList();
        BarScoreService.SettleResult settleResult = scores.settle(round.getId(), items);
        Map<Long, List<RewardLineVO>> rewardMap = applyRewards(round, rankMap);
        return buildResultVO(round.getId(), settleResult, rankMap, rewardMap);
    }

    /**
     * 按名次发奖（决策#4）：读 shop + 赛制 + status=0 的 bar_reward_rule，
     * 赛季覆盖（season_id=本局赛季）优先于门店默认（season_id=0），按名次维度择一；
     * 逐条 changeOnce（biz_type=REWARD，requestId=reward:{roundId}:{userId}:{rank}:{assetType}:{itemId}），
     * uk_asset_request 兜底幂等；无规则 = 空奖励（合法空态）。
     */
    private Map<Long, List<RewardLineVO>> applyRewards(BarTournamentDO round, Map<Long, Integer> rankMap) {
        List<BarRewardRuleDO> rules = rewardRules.selectList(new LambdaQueryWrapper<BarRewardRuleDO>()
                .eq(BarRewardRuleDO::getShopId, round.getShopId())
                .eq(BarRewardRuleDO::getFormatCode, round.getFormatCode())
                .eq(BarRewardRuleDO::getStatus, 0)
                .in(BarRewardRuleDO::getSeasonId, List.of(0L, round.getSeasonId() == null ? 0L : round.getSeasonId())));
        // 按名次分组，赛季覆盖（season_id=本局赛季）整组优先于门店默认（season_id=0），不混用
        Map<Integer, List<BarRewardRuleDO>> overrideByRank = new HashMap<>();
        Map<Integer, List<BarRewardRuleDO>> defaultByRank = new HashMap<>();
        for (BarRewardRuleDO rule : rules) {
            if (round.getSeasonId() != null && Objects.equals(rule.getSeasonId(), round.getSeasonId())) {
                overrideByRank.computeIfAbsent(rule.getRank(), k -> new ArrayList<>()).add(rule);
            } else if (Objects.equals(rule.getSeasonId(), 0L)) {
                defaultByRank.computeIfAbsent(rule.getRank(), k -> new ArrayList<>()).add(rule);
            }
        }
        Map<Long, List<RewardLineVO>> result = new HashMap<>();
        for (Map.Entry<Long, Integer> entry : rankMap.entrySet()) {
            Long userId = entry.getKey();
            Integer rank = entry.getValue();
            List<BarRewardRuleDO> effective = overrideByRank.containsKey(rank)
                    ? overrideByRank.get(rank) : defaultByRank.getOrDefault(rank, List.of());
            List<RewardLineVO> lines = new ArrayList<>();
            for (BarRewardRuleDO rule : effective) {
                BarAssetType type = parseAssetType(rule.getAssetType());
                long itemId = rule.getAssetItemId() == null ? 0L : rule.getAssetItemId();
                if (type == BarAssetType.TICKET && itemId <= 0) throw exception(DEALER_REWARD_RULE_INVALID);
                long amount = rule.getAssetAmount() == null ? 0L : rule.getAssetAmount();
                if (amount <= 0) throw exception(DEALER_REWARD_RULE_INVALID);
                String requestId = "reward:" + round.getId() + ":" + userId + ":" + rank
                        + ":" + rule.getAssetType() + ":" + itemId;
                long afterQty = assets.changeOnce(round.getShopId(), userId, type, itemId, amount,
                        BIZ_REWARD, round.getId(), "第" + rank + "名奖励", requestId);
                lines.add(new RewardLineVO(rank, type.name(), itemId, amount, afterQty));
            }
            result.put(userId, lines);
        }
        return result;
    }

    private BarAssetType parseAssetType(String value) {
        if (value == null) throw exception(DEALER_REWARD_RULE_INVALID);
        try {
            return BarAssetType.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw exception(DEALER_REWARD_RULE_INVALID);
        }
    }

    private SettleResultVO buildResultVO(Long tournamentId, BarScoreService.SettleResult settleResult,
                                         Map<Long, Integer> rankMap, Map<Long, List<RewardLineVO>> rewardMap) {
        // 每人积分变化：结算 + 任务流水按用户聚合（TASK 与 SETTLE 同 bizId=tournamentId）
        List<BarScoreFlowDO> flows = scoreFlows.selectList(new LambdaQueryWrapper<BarScoreFlowDO>()
                .eq(BarScoreFlowDO::getBizId, tournamentId)
                .in(BarScoreFlowDO::getBizType, "SETTLE", "TASK"));
        Map<Long, Long> deltas = flows.stream().collect(Collectors.groupingBy(BarScoreFlowDO::getUserId,
                Collectors.summingLong(BarScoreFlowDO::getDelta)));
        List<PlayerResultVO> players = new ArrayList<>();
        for (Map.Entry<Long, Integer> entry : rankMap.entrySet()) {
            players.add(new PlayerResultVO(entry.getKey(), entry.getValue(),
                    deltas.getOrDefault(entry.getKey(), 0L),
                    rewardMap.getOrDefault(entry.getKey(), List.of())));
        }
        players.sort(Comparator.comparing(PlayerResultVO::rank));
        return new SettleResultVO(tournamentId, settleResult.users(), settleResult.totalPoints(), players);
    }

    // ---------------- 校验与内部 ----------------

    private void requireValidRanks(List<RankEntry> ranks) {
        if (ranks == null || ranks.size() != 3) throw exception(DEALER_SETTLE_RANKS_INVALID);
        Set<Long> userIds = new HashSet<>();
        Set<Integer> rankValues = new HashSet<>();
        for (RankEntry entry : ranks) {
            if (entry == null || entry.userId() == null || entry.userId() <= 0
                    || entry.rank() == null || entry.rank() < 1 || entry.rank() > 3
                    || !userIds.add(entry.userId()) || !rankValues.add(entry.rank())) {
                throw exception(DEALER_SETTLE_RANKS_INVALID);
            }
        }
    }

    private Map<Long, Integer> rankMap(List<RankEntry> ranks) {
        Map<Long, Integer> map = new HashMap<>();
        for (RankEntry entry : ranks) map.put(entry.userId(), entry.rank());
        return map;
    }

    /** ranked 用户必须在本局 round_player 中（局未结算由调用方 status=1 校验保证）。 */
    private void requireRankedInRound(BarTournamentDO round, Map<Long, Integer> rankMap) {
        List<BarRoundPlayerDO> players = roundPlayers.selectList(new LambdaQueryWrapper<BarRoundPlayerDO>()
                .eq(BarRoundPlayerDO::getTournamentId, round.getId())
                .in(BarRoundPlayerDO::getUserId, rankMap.keySet()));
        Set<Long> inRound = players.stream().map(BarRoundPlayerDO::getUserId).collect(Collectors.toSet());
        for (Long userId : rankMap.keySet()) {
            if (!inRound.contains(userId)) throw exception(DEALER_ROUND_PLAYER_NOT_FOUND);
        }
    }

    private BarTournamentDO lockedRound(Long tournamentId) {
        return tournaments.selectList(new LambdaQueryWrapper<BarTournamentDO>()
                .eq(BarTournamentDO::getId, tournamentId).last("FOR UPDATE"))
                .stream().findFirst().orElseThrow(() -> exception(TOURNAMENT_NOT_FOUND));
    }

    @SneakyThrows
    private void writeDraft(BarTournamentDO round, DraftVO draft) {
        round.setResultJson(objectMapper.writeValueAsString(draft));
        if (tournaments.updateById(round) != 1) throw exception(DEALER_SETTLE_REVISION_CONFLICT);
    }

    /** 非草稿 JSON（已结算局的名次数组、空数组、损坏内容）一律视为无草稿。 */
    private DraftVO parseDraft(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            DraftVO draft = objectMapper.readValue(json, DraftVO.class);
            return draft == null || !DRAFT_KIND.equals(draft.kind()) ? null : draft;
        } catch (Exception e) {
            return null;
        }
    }

    /** 供测试与排障：读取当前局草稿（无草稿返回 null）。 */
    public DraftVO currentDraft(Long tournamentId) {
        BarTournamentDO round = tournaments.selectById(tournamentId);
        return round == null ? null : parseDraft(round.getResultJson());
    }
}
