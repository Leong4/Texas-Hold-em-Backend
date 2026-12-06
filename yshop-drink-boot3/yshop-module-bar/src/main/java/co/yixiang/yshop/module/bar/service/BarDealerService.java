package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.module.bar.dal.dataobject.*;
import co.yixiang.yshop.module.bar.dal.mysql.*;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import co.yixiang.yshop.module.bar.service.engine.BarDealerQrToken;
import co.yixiang.yshop.module.bar.service.engine.BarQrToken;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.system.api.permission.PermissionApi;
import co.yixiang.yshop.module.system.api.user.AdminUserApi;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

/**
 * 工作人员域（B2a）：R2 桌码签发、在岗上下（duty）、开局快照、局内看板、下位、入局钩子。
 * 口径：一桌同时仅一名在岗人员（决策#2/#3）；换人 = 原在岗人员先离岗，duty 多行天然留痕；
 * 开局绑定 table_id + dealer_duty_id，一桌仅一局进行中（决策#2，门店锁内应用层校验）。
 * 结算/发奖属 B2b，不在本服务。
 */
@Service
@RequiredArgsConstructor
public class BarDealerService {

    /** 工作人员操作权限点（对应工作人员角色勾选的 bar:dealer:operate） */
    public static final String DEALER_PERMISSION = "bar:dealer:operate";
    /** 默认赛制编码：formatCode 为空时使用；门店须先在工作台配置该赛制（决策#4） */
    public static final String DEFAULT_FORMAT_CODE = "ENTERTAINMENT";
    /** join_type 常量复用 BarRoundJoinService（SEAT 开局占座 / REVIVAL 局中后入座） */
    public static final String JOIN_SEAT = BarRoundJoinService.JOIN_SEAT;

    private final BarShopService shops;
    private final BarTableMapper tables;
    private final BarSeatMapper seats;
    private final BarDealerDutyMapper duties;
    private final BarStaffBindingMapper bindings;
    private final BarRoundPlayerMapper roundPlayers;
    private final BarTournamentMapper tournaments;
    private final BarScoreRuleMapper rules;
    private final BarScoreService scores;
    private final BarSeasonService seasons;
    private final BarBattlesService battles;
    private final BarTournamentEventService tournamentEvents;
    private final MemberUserApi members;
    private final AdminUserApi admins;
    private final PermissionApi permissions;
    private final BarAccess access;

    @Value("${yshop.bar.qr-secret:}") private String secret;

    // ---------------- VO ----------------

    public record DutyVO(Long id, Long shopId, Long tableId, String tableCode, String tableName,
                         Long adminUserId, LocalDateTime claimTime) {}

    public record PlayerVO(Long userId, String nickname, Integer seatNo, String joinType,
                           Integer status, LocalDateTime joinTime, LocalDateTime elimTime) {}

    public record RoundVO(Long tournamentId, Long shopId, Long tableId, Long dealerDutyId,
                          String formatCode, String name, Integer status, LocalDateTime startTime,
                          List<PlayerVO> players) {}

    public record RoundCurrentVO(RoundVO round, List<PlayerVO> players, BarBattlesService.TableVO table,
                                 String approvalState, String revision,
                                 List<BarDealerSettleService.RankEntry> approvalRanks) {}

    /** 开局可选赛制（工作台下拉；与 roundStart 解析 formatCode 同口径） */
    public record DealerFormatVO(String formatCode, String formatName) {}

    // ---------------- R2 工作人员桌码 ----------------

    /** 管理端签发 R2 长期桌码（工作位张贴）。 */
    public String dealerQrToken(Long shopId, Long tableId) {
        shops.requireShop(shopId);
        BarTableDO table = tableId == null ? null : tables.selectById(tableId);
        if (table == null || !Objects.equals(table.getShopId(), shopId)) throw exception(TABLE_NOT_FOUND);
        try {
            return BarDealerQrToken.sign(secret, shopId, tableId);
        } catch (BarQrToken.InvalidException e) {
            throw exception(QR_TOKEN_INVALID);
        }
    }

    // ---------------- 在岗（duty） ----------------

    /**
     * 扫 R2 码上岗。校验链：MEMBER 会话 → DEALER 绑定启用 → admin 账号启用且具备
     * bar:dealer:operate → 门店白名单 → 一桌唯一在岗 → 写 bar_dealer_duty。
     * 换工作人员（决策#3）：旧 duty 先离岗；新 duty、活动局指针及交接事件同事务提交。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public DutyVO dutyClaim(Long shopId, Long userId, String token) {
        requireMemberSession(userId);
        if (shopId == null || shopId <= 0 || userId == null || userId <= 0
                || token == null || token.isBlank() || token.length() > 256) throw exception(INVALID_ARGUMENT);
        // Lock order: shop → existing duty row(s) → tournament row.
        shops.lockShop(shopId);
        BarStaffBindingDO binding = requireDealerIdentity(shopId, userId, null);

        long tableId;
        try {
            if (secret == null || secret.isBlank()) throw new BarQrToken.InvalidException();
            BarDealerQrToken.Target target = BarDealerQrToken.verify(secret, token);
            if (target.shopId() != shopId) throw new BarQrToken.InvalidException();
            tableId = target.tableId();
        } catch (BarQrToken.InvalidException e) {
            throw exception(QR_TOKEN_INVALID);
        }
        BarTableDO table = tables.selectById(tableId);
        if (table == null || !Objects.equals(table.getShopId(), shopId)) throw exception(TABLE_NOT_FOUND);

        List<BarDealerDutyDO> tableDuties = duties.selectList(new LambdaQueryWrapper<BarDealerDutyDO>()
                .eq(BarDealerDutyDO::getTableId, tableId).eq(BarDealerDutyDO::getStatus, 0)
                .orderByDesc(BarDealerDutyDO::getId).last("FOR UPDATE"));
        BarDealerDutyDO activeTableDuty = null;
        if (!tableDuties.isEmpty()) {
            if (tableDuties.size() != 1) throw exception(DEALER_DUTY_CONFLICT);
            activeTableDuty = tableDuties.get(0);
            if (Objects.equals(activeTableDuty.getShopId(), shopId)
                    && Objects.equals(activeTableDuty.getUserId(), userId)) {
                requireDealerIdentity(shopId, userId, activeTableDuty.getAdminUserId());
                return dutyVO(activeTableDuty, table);
            }
        }

        List<BarDealerDutyDO> selfDuties = duties.selectList(new LambdaQueryWrapper<BarDealerDutyDO>()
                .eq(BarDealerDutyDO::getUserId, userId).eq(BarDealerDutyDO::getStatus, 0)
                .orderByDesc(BarDealerDutyDO::getId).last("FOR UPDATE"));
        if (!selfDuties.isEmpty()) throw exception(DEALER_DUTY_CONFLICT);

        // A claim may take over the current table duty during a running round. The shop mutex
        // serializes claim/revoke/release; lock the prior duty before the round row.
        BarTournamentDO discoveredRound = activeRound(shopId, tableId);
        BarDealerDutyDO oldDuty = null;
        if (activeTableDuty != null) {
            if (discoveredRound == null
                    || !Objects.equals(discoveredRound.getDealerDutyId(), activeTableDuty.getId())) {
                throw exception(DEALER_DUTY_CONFLICT);
            }
            oldDuty = lockedDuty(activeTableDuty.getId());
            if (oldDuty == null || !Integer.valueOf(0).equals(oldDuty.getStatus())
                    || !Objects.equals(oldDuty.getShopId(), shopId)
                    || !Objects.equals(oldDuty.getTableId(), tableId)) {
                throw exception(DEALER_DUTY_CONFLICT);
            }
        } else if (discoveredRound != null && discoveredRound.getDealerDutyId() != null) {
            // P0 revocation or a voluntary release may have closed the prior duty while the
            // same round remains open. Preserve that old duty reference in the handoff event.
            oldDuty = lockedDuty(discoveredRound.getDealerDutyId());
            if (oldDuty == null || !Objects.equals(oldDuty.getShopId(), shopId)
                    || !Objects.equals(oldDuty.getTableId(), tableId)
                    || !Integer.valueOf(1).equals(oldDuty.getStatus())) {
                throw exception(DEALER_DUTY_CONFLICT);
            }
        }

        LocalDateTime now = BarBusinessDay.now().withNano(0);
        if (activeTableDuty != null) {
            int closed = duties.update(null, new LambdaUpdateWrapper<BarDealerDutyDO>()
                    .eq(BarDealerDutyDO::getId, activeTableDuty.getId())
                    .eq(BarDealerDutyDO::getStatus, 0)
                    .set(BarDealerDutyDO::getStatus, 1)
                    .set(BarDealerDutyDO::getReleaseTime, now));
            if (closed != 1) throw exception(DEALER_DUTY_CONFLICT);
        }
        BarDealerDutyDO duty = new BarDealerDutyDO();
        duty.setShopId(shopId); duty.setTableId(tableId); duty.setUserId(userId);
        duty.setAdminUserId(binding.getAdminUserId()); duty.setStatus(0); duty.setClaimTime(now);
        duties.insert(duty);

        if (discoveredRound != null) {
            BarTournamentDO lockedRound = activeRoundForUpdate(shopId, tableId);
            if (lockedRound == null || !Objects.equals(lockedRound.getId(), discoveredRound.getId())
                    || !Objects.equals(lockedRound.getDealerDutyId(), discoveredRound.getDealerDutyId())) {
                throw exception(DEALER_DUTY_CONFLICT);
            }
            LambdaUpdateWrapper<BarTournamentDO> update = new LambdaUpdateWrapper<BarTournamentDO>()
                    .eq(BarTournamentDO::getId, lockedRound.getId())
                    .eq(BarTournamentDO::getStatus, 1);
            if (lockedRound.getDealerDutyId() == null) {
                update.isNull(BarTournamentDO::getDealerDutyId);
            } else {
                update.eq(BarTournamentDO::getDealerDutyId, lockedRound.getDealerDutyId());
            }
            if (tournaments.update(null, update.set(BarTournamentDO::getDealerDutyId, duty.getId())) != 1) {
                throw exception(DEALER_DUTY_CONFLICT);
            }
            lockedRound.setDealerDutyId(duty.getId());
            tournamentEvents.recordHandoff(lockedRound, oldDuty, duty, userId);
        }
        return dutyVO(duty, table);
    }

    /** 本人离岗（release 无参，前提=同一时刻本人仅一处在岗）。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void dutyRelease(Long userId) {
        requireMemberSession(userId);
        if (userId == null || userId <= 0) throw exception(INVALID_ARGUMENT);
        BarDealerDutyDO duty = duties.selectOne(new LambdaQueryWrapper<BarDealerDutyDO>()
                .eq(BarDealerDutyDO::getUserId, userId).eq(BarDealerDutyDO::getStatus, 0)
                .orderByDesc(BarDealerDutyDO::getId).last("LIMIT 1"));
        if (duty == null) throw exception(DEALER_DUTY_NOT_FOUND);
        shops.lockShop(duty.getShopId());
        BarDealerDutyDO locked = lockedDuty(duty.getId());
        if (locked == null || !Integer.valueOf(0).equals(locked.getStatus())
                || !Objects.equals(locked.getUserId(), userId)
                || !Objects.equals(locked.getShopId(), duty.getShopId())) {
            throw exception(DEALER_DUTY_NOT_FOUND);
        }
        int changed = duties.update(null, new LambdaUpdateWrapper<BarDealerDutyDO>()
                .eq(BarDealerDutyDO::getId, locked.getId()).eq(BarDealerDutyDO::getStatus, 0)
                .set(BarDealerDutyDO::getStatus, 1).set(BarDealerDutyDO::getReleaseTime, BarBusinessDay.now().withNano(0)));
        if (changed != 1) throw exception(DEALER_DUTY_NOT_FOUND);
    }

    /** 本人在岗信息（桌号等）；无在岗返回 null。 */
    public DutyVO dutyCurrent(Long userId) {
        requireMemberSession(userId);
        if (userId == null || userId <= 0) throw exception(INVALID_ARGUMENT);
        BarDealerDutyDO duty = duties.selectOne(new LambdaQueryWrapper<BarDealerDutyDO>()
                .eq(BarDealerDutyDO::getUserId, userId).eq(BarDealerDutyDO::getStatus, 0)
                .orderByDesc(BarDealerDutyDO::getId).last("LIMIT 1"));
        if (duty == null) return null;
        BarTableDO table = tables.selectById(duty.getTableId());
        return new DutyVO(duty.getId(), duty.getShopId(), duty.getTableId(),
                table == null ? null : table.getTableCode(), table == null ? null : table.getName(),
                duty.getAdminUserId(), duty.getClaimTime());
    }

    // ---------------- 开局 ----------------

    /**
     * 开始游戏：本人在岗于此桌 + 该桌无进行中局 → 复用 BarScoreService.createTournament
     * （status=1，冻结规则快照）→ 落 table_id + dealer_duty_id → 快照当前占用座位为
     * bar_round_player（join_type=SEAT, status=0）。
     * formatCode 为空时默认 ENTERTAINMENT（决策#4）；无该赛制则提示先在工作台配置。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public RoundVO roundStart(Long userId, Long tableId, String formatCode) {
        if (tableId == null || tableId <= 0 || (formatCode != null && formatCode.length() > 50)) throw exception(INVALID_ARGUMENT);
        BarDealerDutyDO fresh = lockAuthorizedDuty(userId, tableId);
        BarTableDO table = tables.selectById(tableId);
        if (table == null || !Objects.equals(table.getShopId(), fresh.getShopId())) throw exception(TABLE_NOT_FOUND);
        if (seats.selectCount(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, fresh.getShopId()).eq(BarSeatDO::getTableId, tableId)
                .eq(BarSeatDO::getStatus, 1).isNotNull(BarSeatDO::getUserId)
                .gt(BarSeatDO::getSeatNo, BarSeatDO.MAX_SEAT_NO)) > 0) {
            throw exception(TABLE_SEAT_RANGE_INVALID);
        }
        if (tournaments.selectCount(new LambdaQueryWrapper<BarTournamentDO>()
                .eq(BarTournamentDO::getShopId, fresh.getShopId())
                .eq(BarTournamentDO::getTableId, tableId)
                .eq(BarTournamentDO::getStatus, 1)) > 0) throw exception(DEALER_ROUND_EXISTS);

        String code = formatCode == null || formatCode.isBlank()
                ? resolveDefaultFormat(fresh.getShopId()) : formatCode.trim();
        LocalDateTime now = BarBusinessDay.now().withNano(0);
        String name = (table.getTableCode() == null ? String.valueOf(tableId) : table.getTableCode())
                + "·" + now.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"));
        Long tournamentId = scores.createTournament(fresh.getShopId(), code, name, now);
        BarTournamentDO round = tournaments.selectById(tournamentId);
        round.setTableId(tableId); round.setDealerDutyId(fresh.getId());
        tournaments.updateById(round);

        // 开局快照：该桌当前占用座位全部入局（join_type=SEAT）
        List<BarSeatDO> occupied = seats.selectList(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, fresh.getShopId()).eq(BarSeatDO::getTableId, tableId)
                .eq(BarSeatDO::getStatus, 1).isNotNull(BarSeatDO::getUserId)
                .gt(BarSeatDO::getSeatNo, 0).le(BarSeatDO::getSeatNo, BarSeatDO.MAX_SEAT_NO)
                .orderByAsc(BarSeatDO::getSeatNo));
        for (BarSeatDO seat : occupied) {
            BarRoundPlayerDO player = new BarRoundPlayerDO();
            player.setTournamentId(tournamentId); player.setShopId(fresh.getShopId());
            player.setUserId(seat.getUserId()); player.setSeatNo(seat.getSeatNo());
            player.setSeatTableId(tableId); player.setJoinType(JOIN_SEAT);
            player.setStatus(0); player.setJoinTime(now);
            roundPlayers.insert(player);
        }
        return new RoundVO(tournamentId, fresh.getShopId(), tableId, fresh.getId(), code,
                name, 1, now, loadPlayers(tournamentId));
    }

    // ---------------- 开局赛制下拉 ----------------

    /**
     * 开局可选赛制列表（小程序工作台下拉）。鉴权链：MEMBER 会话 → 门店有效 →
     * 本人存在启用的 DEALER 绑定（bar_staff_binding: shopId+userId+roleType=DEALER+status=0）。
     * 取数与 roundStart 解析 formatCode 同口径：bar_score_rule 中 status=0 且
     * season_id ∈ {0, 当前赛季}（无赛季时仅 0=门店默认）；同一赛制的赛季行覆盖门店默认行
     * （同 findRule 的 orderByDesc(seasonId) 优先级），按 formatCode 去重后升序返回。
     */
    @Transactional(readOnly = true)
    public List<DealerFormatVO> listDealerFormats(Long shopId, Long userId) {
        requireMemberSession(userId);
        if (shopId == null || shopId <= 0 || userId == null || userId <= 0) throw exception(INVALID_ARGUMENT);
        requireDealerIdentity(shopId, userId, null);
        Long seasonId = null;
        try {
            seasonId = seasons.currentSeason(shopId).getId();
        } catch (RuntimeException ignored) {
            // 无赛季时仅按门店默认（season_id=0）规则解析（同 resolveDefaultFormat）
        }
        List<BarScoreRuleDO> rows = rules.selectList(new LambdaQueryWrapper<BarScoreRuleDO>()
                .eq(BarScoreRuleDO::getShopId, shopId)
                .eq(BarScoreRuleDO::getStatus, 0)
                .in(BarScoreRuleDO::getSeasonId, seasonId == null ? List.of(0L) : List.of(0L, seasonId))
                .orderByDesc(BarScoreRuleDO::getSeasonId, BarScoreRuleDO::getId));
        return rows.stream()
                .collect(Collectors.toMap(BarScoreRuleDO::getFormatCode, r -> r, (first, ignored) -> first))
                .values().stream()
                .sorted(Comparator.comparing(BarScoreRuleDO::getFormatCode))
                .map(r -> new DealerFormatVO(r.getFormatCode(), r.getFormatName()))
                .toList();
    }

    // ---------------- 局内看板 ----------------

    /** 当前局 + 局内玩家（昵称/座位号/在场状态）+ 桌位状态。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public RoundCurrentVO roundCurrent(Long userId, Long tableId) {
        BarDealerDutyDO duty = lockAuthorizedDuty(userId, tableId);
        BarTournamentDO round = activeRound(duty.getShopId(), tableId);
        List<PlayerVO> players = round == null ? List.of() : loadPlayers(round.getId());
        BarBattlesService.TableVO table = battles.table(duty.getShopId(), tableId);
        BarTournamentEventService.ReviewInfo approval = tournamentEvents.reviewInfo(round);
        RoundVO vo = round == null ? null : new RoundVO(round.getId(), round.getShopId(), tableId,
                round.getDealerDutyId(), round.getFormatCode(), round.getName(), round.getStatus(),
                round.getStartTime(), players);
        return new RoundCurrentVO(vo, players, table, approval.approvalState(), approval.revision(),
                approval.approvalRanks());
    }

    // ---------------- 下位 ----------------

    /**
     * 工作人员下位：局进行中 + 本人在岗于该局桌台 + 目标在场 → round_player.status=1（elim_time）
     * → CAS 释放其座位（与 leave 同口径）；桌台空则恢复空闲。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void seatKick(Long userId, Long tournamentId, Long targetUserId) {
        if (tournamentId == null || tournamentId <= 0 || targetUserId == null || targetUserId <= 0) throw exception(INVALID_ARGUMENT);
        BarTournamentDO round = tournaments.selectById(tournamentId);
        if (round == null) throw exception(TOURNAMENT_NOT_FOUND);
        if (!Integer.valueOf(1).equals(round.getStatus())) throw exception(TOURNAMENT_STATUS_INVALID);
        BarDealerDutyDO duty = lockAuthorizedDuty(userId, round.getTableId());
        if (!Objects.equals(duty.getShopId(), round.getShopId())) throw exception(DEALER_NOT_ON_DUTY_TABLE);
        // 门店锁内重读，串行化与顾客 leave/新客 claim 的座位竞态
        BarTournamentDO locked = tournaments.selectList(new LambdaQueryWrapper<BarTournamentDO>()
                .eq(BarTournamentDO::getId, tournamentId).last("FOR UPDATE")).stream().findFirst()
                .orElseThrow(() -> exception(TOURNAMENT_NOT_FOUND));
        if (!Integer.valueOf(1).equals(locked.getStatus())) throw exception(TOURNAMENT_STATUS_INVALID);
        if (!Objects.equals(locked.getShopId(), duty.getShopId())
                || !Objects.equals(locked.getTableId(), duty.getTableId())) throw exception(DEALER_NOT_ON_DUTY_TABLE);
        BarRoundPlayerDO player = roundPlayers.selectOne(new LambdaQueryWrapper<BarRoundPlayerDO>()
                .eq(BarRoundPlayerDO::getTournamentId, tournamentId)
                .eq(BarRoundPlayerDO::getUserId, targetUserId).last("LIMIT 1"));
        if (player == null || !Integer.valueOf(0).equals(player.getStatus())) throw exception(DEALER_ROUND_PLAYER_NOT_FOUND);
        int changed = roundPlayers.update(null, new LambdaUpdateWrapper<BarRoundPlayerDO>()
                .eq(BarRoundPlayerDO::getId, player.getId()).eq(BarRoundPlayerDO::getStatus, 0)
                .set(BarRoundPlayerDO::getStatus, 1).set(BarRoundPlayerDO::getElimTime, BarBusinessDay.now().withNano(0)));
        if (changed != 1) throw exception(DEALER_ROUND_PLAYER_NOT_FOUND);
        // 释放座位（CAS：必须仍由该用户占用）；顾客已自行 leave 时 CAS 为 0 行，属已释放，不再动桌台
        int seatRows = seats.update(null, new LambdaUpdateWrapper<BarSeatDO>()
                .set(BarSeatDO::getUserId, null).set(BarSeatDO::getStatus, 0).set(BarSeatDO::getSeatTime, null)
                .eq(BarSeatDO::getShopId, locked.getShopId()).eq(BarSeatDO::getTableId, locked.getTableId())
                .eq(BarSeatDO::getSeatNo, player.getSeatNo())
                .eq(BarSeatDO::getUserId, targetUserId).eq(BarSeatDO::getStatus, 1));
        if (seatRows == 1 && seats.selectCount(new LambdaQueryWrapper<BarSeatDO>()
                .eq(BarSeatDO::getShopId, locked.getShopId()).eq(BarSeatDO::getTableId, locked.getTableId())
                .eq(BarSeatDO::getStatus, 1).gt(BarSeatDO::getSeatNo, 0)) == 0) {
            tables.update(null, new LambdaUpdateWrapper<BarTableDO>()
                    .set(BarTableDO::getStatus, 0)
                    .eq(BarTableDO::getShopId, locked.getShopId()).eq(BarTableDO::getId, locked.getTableId()));
        }
    }

    // ---------------- 内部 ----------------

    private BarDealerDutyDO requireDutyOnTable(Long userId, Long tableId) {
        if (userId == null || userId <= 0) throw exception(INVALID_ARGUMENT);
        BarDealerDutyDO duty = duties.selectOne(new LambdaQueryWrapper<BarDealerDutyDO>()
                .eq(BarDealerDutyDO::getUserId, userId).eq(BarDealerDutyDO::getStatus, 0)
                .orderByDesc(BarDealerDutyDO::getId).last("LIMIT 1"));
        if (duty == null || !Objects.equals(duty.getTableId(), tableId)) throw exception(DEALER_NOT_ON_DUTY_TABLE);
        return duty;
    }

    /** 门店锁内重读 duty 并逐次复核会员、绑定员工账号、操作权限与门店范围。 */
    BarDealerDutyDO lockAuthorizedDuty(Long userId, Long tableId) {
        requireMemberSession(userId);
        BarDealerDutyDO duty = requireDutyOnTable(userId, tableId);
        shops.lockShop(duty.getShopId());
        BarDealerDutyDO fresh = lockedDuty(duty.getId());
        if (fresh == null || !Integer.valueOf(0).equals(fresh.getStatus())
                || !Objects.equals(fresh.getUserId(), userId)
                || !Objects.equals(fresh.getShopId(), duty.getShopId())
                || !Objects.equals(fresh.getTableId(), tableId)) throw exception(DEALER_NOT_ON_DUTY_TABLE);
        requireDealerIdentity(fresh.getShopId(), userId, fresh.getAdminUserId());
        return fresh;
    }

    private BarStaffBindingDO requireDealerIdentity(Long shopId, Long userId, Long expectedAdminUserId) {
        shops.requireShop(shopId);
        shops.requireMember(userId);
        BarStaffBindingDO binding = bindings.selectOne(new LambdaQueryWrapper<BarStaffBindingDO>()
                .eq(BarStaffBindingDO::getShopId, shopId).eq(BarStaffBindingDO::getUserId, userId)
                .eq(BarStaffBindingDO::getRoleType, "DEALER").eq(BarStaffBindingDO::getStatus, 0)
                .last("LIMIT 1"));
        if (binding == null) throw exception(DEALER_NOT_BOUND);
        if (expectedAdminUserId != null && !Objects.equals(expectedAdminUserId, binding.getAdminUserId())) {
            throw exception(DEALER_PERMISSION_DENIED);
        }
        if (binding.getAdminUserId() == null) throw exception(DEALER_PERMISSION_DENIED);
        var admin = admins.getUser(binding.getAdminUserId());
        if (admin == null || !Objects.equals(admin.getId(), binding.getAdminUserId())
                || !Integer.valueOf(0).equals(admin.getStatus())) throw exception(DEALER_PERMISSION_DENIED);
        if (!permissions.hasAnyPermissions(binding.getAdminUserId(), DEALER_PERMISSION)) throw exception(DEALER_PERMISSION_DENIED);
        var scope = access.getAdminShops() == null ? null : access.getAdminShops().get(binding.getAdminUserId());
        if (scope == null || !scope.contains(shopId)) throw exception(DEALER_PERMISSION_DENIED);
        return binding;
    }

    private void requireMemberSession(Long userId) {
        var login = SecurityFrameworkUtils.getLoginUser();
        if (login == null || !UserTypeEnum.MEMBER.getValue().equals(login.getUserType())
                || login.getId() == null || !Objects.equals(login.getId(), userId)) throw exception(FORBIDDEN);
    }

    private BarTournamentDO activeRound(Long shopId, Long tableId) {
        return tournaments.selectList(new LambdaQueryWrapper<BarTournamentDO>()
                .eq(BarTournamentDO::getShopId, shopId).eq(BarTournamentDO::getTableId, tableId)
                .eq(BarTournamentDO::getStatus, 1).orderByDesc(BarTournamentDO::getId)
                .last("LIMIT 1")).stream().findFirst().orElse(null);
    }

    private BarTournamentDO activeRoundForUpdate(Long shopId, Long tableId) {
        List<BarTournamentDO> rounds = tournaments.selectList(new LambdaQueryWrapper<BarTournamentDO>()
                .eq(BarTournamentDO::getShopId, shopId).eq(BarTournamentDO::getTableId, tableId)
                .eq(BarTournamentDO::getStatus, 1).orderByDesc(BarTournamentDO::getId).last("FOR UPDATE"));
        if (rounds.size() > 1) throw exception(DEALER_ROUND_EXISTS);
        return rounds.isEmpty() ? null : rounds.get(0);
    }

    private BarDealerDutyDO lockedDuty(Long dutyId) {
        return duties.selectList(new LambdaQueryWrapper<BarDealerDutyDO>()
                .eq(BarDealerDutyDO::getId, dutyId).last("FOR UPDATE"))
                .stream().findFirst().orElse(null);
    }

    private DutyVO dutyVO(BarDealerDutyDO duty, BarTableDO table) {
        return new DutyVO(duty.getId(), duty.getShopId(), duty.getTableId(), table.getTableCode(),
                table.getName(), duty.getAdminUserId(), duty.getClaimTime());
    }

    private List<PlayerVO> loadPlayers(Long tournamentId) {
        List<BarRoundPlayerDO> rows = roundPlayers.selectList(new LambdaQueryWrapper<BarRoundPlayerDO>()
                .eq(BarRoundPlayerDO::getTournamentId, tournamentId)
                .orderByAsc(BarRoundPlayerDO::getSeatNo));
        if (rows.isEmpty()) return List.of();
        List<Long> userIds = rows.stream().map(BarRoundPlayerDO::getUserId).distinct().toList();
        Map<Long, String> nicknames = members.getUserMap(userIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> e.getValue().getNickname()));
        return rows.stream().map(p -> new PlayerVO(p.getUserId(), nicknames.get(p.getUserId()),
                p.getSeatNo(), p.getJoinType(), p.getStatus(), p.getJoinTime(), p.getElimTime())).toList();
    }

    /** 默认赛制解析：ENTERTAINMENT，查 0 赛季默认 + 当赛季覆盖（同 findRule 优先级）；无则明确报错。 */
    private String resolveDefaultFormat(Long shopId) {
        Long seasonId = null;
        try {
            seasonId = seasons.currentSeason(shopId).getId();
        } catch (RuntimeException ignored) {
            // 无赛季时仅按门店默认（season_id=0）规则解析
        }
        var found = rules.selectList(new LambdaQueryWrapper<BarScoreRuleDO>()
                .eq(BarScoreRuleDO::getShopId, shopId)
                .eq(BarScoreRuleDO::getFormatCode, DEFAULT_FORMAT_CODE)
                .eq(BarScoreRuleDO::getStatus, 0)
                .in(BarScoreRuleDO::getSeasonId, seasonId == null ? List.of(0L) : List.of(0L, seasonId))
                .orderByDesc(BarScoreRuleDO::getSeasonId).last("LIMIT 1"));
        if (found.isEmpty()) throw exception(DEALER_FORMAT_NOT_FOUND);
        return found.get(0).getFormatCode();
    }
}
