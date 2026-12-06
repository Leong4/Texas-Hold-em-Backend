package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.framework.common.exception.ErrorCode;
import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentEventDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarTournamentEventMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarTournamentMapper;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import co.yixiang.yshop.module.system.api.permission.PermissionApi;
import co.yixiang.yshop.module.system.api.user.AdminUserApi;
import co.yixiang.yshop.module.system.api.user.dto.AdminUserRespDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

/**
 * 工作人员结算发奖与审批（B2b）H2 测试：直接结算（积分+奖励+幂等）、
 * 工作人员在名次→pending→approve/reject、ranks 校验拒绝、奖励配置错误整体回滚、空奖励合法态。
 */
@Import({BarDealerService.class, BarDealerSettleService.class, BarDealerManageService.class, BarScoreService.class, BarSeasonService.class,
        BarAssetService.class, BarShopService.class, BarBattlesService.class, BarTournamentEventService.class, ObjectMapper.class})
@TestPropertySource(properties = {
        "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:bardealersettle;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.datasource.username=${bar.audit.jdbc-user:sa}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.sql.init.mode=always", "yshop.bar.qr-secret=synthetic-dealer-settle-secret"})
@Sql(scripts = "/sql/bar_full_clean.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarDealerSettleServiceTest extends BaseDbUnitTest {

    @Resource BarDealerService dealer;
    @Resource BarDealerSettleService settleService;
    @Resource BarDealerManageService dealerManage;
    @Resource BarSeasonService seasons;
    @Resource BarAssetService assets;
    @Resource BarTournamentMapper tournaments;
    @Resource DataSource dataSource;
    @MockitoBean MemberUserApi members;
    @MockitoBean AdminUserApi admins;
    @MockitoBean PermissionApi permissions;
    @MockitoBean BarAccess access;
    @MockitoSpyBean BarTournamentEventMapper tournamentEvents;
    JdbcTemplate jdbc;
    MockedStatic<SecurityFrameworkUtils> security;
    LoginUser login;

    static final long SHOP = 1001L, TABLE = 1L, ADMIN = 9003L;
    static final long DEALER = 90001L, P1 = 90002L, P2 = 90003L, P3 = 90004L;
    static final String SECRET = "synthetic-dealer-settle-secret";

    LocalDate day;
    Long seasonId;

    @BeforeEach
    void setup() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'settle shop',0)");
        jdbc.update("INSERT INTO bar_table(id,shop_id,table_code,name,status) VALUES(1,1001,'T1','settle table',0),(2,1001,'T2','other table',0)");
        for (int n = 1; n <= 9; n++) jdbc.update("INSERT INTO bar_seat(id,shop_id,table_id,seat_no,status) VALUES(?,1001,1,?,0)", 10 + n, n);
        jdbc.update("INSERT INTO bar_ticket_item(id,shop_id,name,denom_fen,status) VALUES(1,1001,'entrance',8800,0)");
        jdbc.update("INSERT INTO bar_score_rule(shop_id,season_id,format_code,format_name,seat_point,rebuy_point,first_point,second_point,third_point,first_win_point,status) "
                + "VALUES(1001,0,'ENTERTAINMENT','娱乐赛',1,0,3,2,1,1,0)");
        day = BarBusinessDay.bizDateOf(LocalDateTime.now()).minusDays(1);
        seasonId = seasons.createSeason(SHOP, "settle season", day.minusDays(20).atTime(12, 0), day.plusDays(60).atTime(12, 0), 0, 0);
        jdbc.update("INSERT INTO bar_staff_binding(shop_id,user_id,admin_user_id,role_type,status) VALUES(1001,?,?,'DEALER',0)", DEALER, ADMIN);
        when(members.getUser(anyLong())).thenAnswer(call -> {
            var member = new MemberUserRespDTO();
            member.setId(call.getArgument(0));
            member.setNickname("玩家" + call.getArgument(0));
            member.setStatus(0);
            return member;
        });
        var admin = new AdminUserRespDTO();
        admin.setId(ADMIN);
        admin.setStatus(0);
        when(admins.getUser(ADMIN)).thenReturn(admin);
        when(permissions.hasAnyPermissions(ADMIN, BarDealerService.DEALER_PERMISSION)).thenReturn(true);
        when(access.getAdminShops()).thenReturn(Map.of(ADMIN, Set.of(SHOP)));
        login = new LoginUser().setId(DEALER).setUserType(UserTypeEnum.MEMBER.getValue());
        security = org.mockito.Mockito.mockStatic(SecurityFrameworkUtils.class);
        security.when(SecurityFrameworkUtils::getLoginUser).thenAnswer(ignored -> login);
        security.when(SecurityFrameworkUtils::getLoginUserId).thenAnswer(ignored -> login == null ? null : login.getId());
    }

    @AfterEach
    void close() { security.close(); }

    /** 名次规则（门店默认 season 0） */
    private void reward(int rank, String type, long itemId, long amount) {
        jdbc.update("INSERT INTO bar_reward_rule(shop_id,season_id,format_code,`rank`,asset_type,asset_item_id,asset_amount,status) "
                + "VALUES(1001,0,'ENTERTAINMENT',?,?,?,?,0)", rank, type, itemId, amount);
    }

    private void occupy(int seatId, long userId) {
        jdbc.update("UPDATE bar_seat SET status=1, user_id=?, seat_time=NOW() WHERE id=?", userId, seatId);
        jdbc.update("UPDATE bar_table SET status=1 WHERE id=1");
    }

    /** 工作人员上岗 + 3 名玩家开局（P1/P2/P3），返回局编号 */
    private Long roundReady() {
        occupy(12, P1);
        occupy(13, P2);
        occupy(14, P3);
        login.setId(DEALER);
        dealer.dutyClaim(SHOP, DEALER, dealer.dealerQrToken(SHOP, TABLE));
        return dealer.roundStart(DEALER, TABLE, null).tournamentId();
    }

    private Long roundReadyWithDealer() {
        occupy(11, DEALER);
        occupy(12, P1);
        occupy(13, P2);
        login.setId(DEALER);
        dealer.dutyClaim(SHOP, DEALER, dealer.dealerQrToken(SHOP, TABLE));
        return dealer.roundStart(DEALER, TABLE, null).tournamentId();
    }

    /** 关闭赛季起点至目标日的全部营业日，满足结算前置（requirePriorDaysClosed） */
    private void closeThrough(LocalDate target) {
        for (LocalDate d = day.minusDays(20); !d.isAfter(target); d = d.plusDays(1)) {
            jdbc.update("INSERT INTO bar_day_close(shop_id,season_id,biz_date) VALUES(?,?,?)", SHOP, seasonId, d);
        }
    }

    private List<BarDealerSettleService.RankEntry> ranks(long u1, long u2, long u3) {
        return List.of(new BarDealerSettleService.RankEntry(u1, 1),
                new BarDealerSettleService.RankEntry(u2, 2),
                new BarDealerSettleService.RankEntry(u3, 3));
    }

    private String currentRevision(Long roundId) {
        login.setId(DEALER);
        var current = dealer.roundCurrent(DEALER, TABLE);
        assertNotNull(current.round());
        assertEquals(roundId, current.round().tournamentId());
        return current.revision();
    }

    private int chipQty(long userId) {
        var list = jdbc.queryForList("SELECT qty FROM bar_member_asset WHERE shop_id=1001 AND user_id=? AND asset_type='CHIP'", Integer.class, userId);
        return list.isEmpty() ? 0 : list.get(0);
    }

    private void assertRejectedWithoutSettlement(Long roundId, ErrorCode errorCode) {
        assertServiceException(() -> settleService.submit(DEALER, roundId, ranks(DEALER, P1, P2)), errorCode);
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertNull(settleService.currentDraft(roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow", Integer.class));
    }

    // ---------------- 直接结算 ----------------

    @Test
    void directSettleAwardsScoresRewardsAndIdempotentReplay() {
        reward(1, "CHIP", 0, 5);
        reward(2, "CHIP", 0, 3);
        reward(3, "CHIP", 0, 1);
        Long roundId = roundReady();
        closeThrough(day);

        var submit = settleService.submit(DEALER, roundId, ranks(P1, P2, P3));
        assertFalse(submit.pendingApproval());
        var result = submit.result();
        assertEquals(roundId, result.tournamentId());
        assertEquals(3, result.playerCount());
        assertEquals(1, result.players().get(0).rank());

        // 局已结算、result_json 为名次数组（draft 清除）
        assertEquals(2, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        String resultJson = jdbc.queryForObject("SELECT result_json FROM bar_tournament WHERE id=?", String.class, roundId);
        assertNotNull(resultJson);
        assertTrue(resultJson.contains("\"rank\""));
        assertFalse(resultJson.contains(BarDealerSettleService.DRAFT_KIND));
        assertNull(settleService.currentDraft(roundId));

        // 积分流水：SETTLE+TASK 按 biz_id 聚合，VO 的每人积分变化与库一致
        int flowCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM bar_score_flow WHERE biz_id=? AND biz_type IN ('SETTLE','TASK')", Integer.class, roundId);
        assertTrue(flowCount >= 3);
        for (var player : result.players()) {
            Long dbDelta = jdbc.queryForObject(
                    "SELECT COALESCE(SUM(delta),0) FROM bar_score_flow WHERE biz_id=? AND user_id=? AND biz_type IN ('SETTLE','TASK')",
                    Long.class, roundId, player.userId());
            assertEquals(dbDelta, player.scoreDelta());
        }
        assertTrue(result.totalPoints() > 0);

        // 奖励落库：REWARD 流水 + 余额，requestId 幂等重放不重复入账
        assertEquals(3, jdbc.queryForObject(
                "SELECT COUNT(*) FROM bar_asset_flow WHERE biz_type='REWARD' AND biz_id=?", Integer.class, roundId));
        assertEquals(5, chipQty(P1));
        assertEquals(3, chipQty(P2));
        assertEquals(1, chipQty(P3));
        var flow = jdbc.queryForMap(
                "SELECT request_id, delta, after_qty FROM bar_asset_flow WHERE biz_type='REWARD' AND biz_id=? AND user_id=?", roundId, P1);
        assertEquals("reward:" + roundId + ":" + P1 + ":1:CHIP:0", flow.get("request_id"));
        long after = ((Number) flow.get("after_qty")).longValue();
        long replay = assets.changeOnce(SHOP, P1, co.yixiang.yshop.module.bar.enums.BarAssetType.CHIP, 0L, 5,
                BarDealerSettleService.BIZ_REWARD, roundId, "第1名奖励", "reward:" + roundId + ":" + P1 + ":1:CHIP:0");
        assertEquals(after, replay);
        assertEquals(5, chipQty(P1));
        assertEquals(3, jdbc.queryForObject(
                "SELECT COUNT(*) FROM bar_asset_flow WHERE biz_type='REWARD' AND biz_id=?", Integer.class, roundId));

        // 整局重放被拒（status=2 引擎拒绝；uk_asset_request 兜底不重复发奖）
        assertServiceException(() -> settleService.submit(DEALER, roundId, ranks(P1, P2, P3)), TOURNAMENT_STATUS_INVALID);
        assertServiceException(() -> settleService.approve(ADMIN, roundId, "stale"), TOURNAMENT_STATUS_INVALID);
    }

    @Test
    void noRewardRulesMeansScoreOnlyEmptyState() {
        Long roundId = roundReady();
        closeThrough(day);
        var submit = settleService.submit(DEALER, roundId, ranks(P1, P2, P3));
        assertFalse(submit.pendingApproval());
        assertEquals(2, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow", Integer.class));
        for (var player : submit.result().players()) {
            assertTrue(player.rewards().isEmpty());
            assertTrue(player.scoreDelta() > 0);
        }
    }

    @Test
    void seasonOverrideReplacesDefaultRewardPerRank() {
        reward(1, "CHIP", 0, 1);
        jdbc.update("INSERT INTO bar_reward_rule(shop_id,season_id,format_code,`rank`,asset_type,asset_item_id,asset_amount,status) "
                + "VALUES(1001,?,'ENTERTAINMENT',1,'CHIP',0,9,0)", seasonId);
        Long roundId = roundReady();
        closeThrough(day);
        var result = settleService.submit(DEALER, roundId, ranks(P1, P2, P3)).result();
        assertEquals(9, chipQty(P1));
        // 第 2/3 名无赛季覆盖也无默认 → 空奖励
        assertEquals(0, chipQty(P2));
        assertEquals(0, chipQty(P3));
        assertEquals(1, result.players().get(0).rewards().size());
        assertEquals(9L, result.players().get(0).rewards().get(0).amount());
    }

    // ---------------- 审批分叉（决策#8×#9） ----------------

    @Test
    void dealerInRanksPendsThenApproveSettles() {
        reward(1, "CHIP", 0, 5);
        occupy(11, DEALER); // 工作人员本人占座参玩（决策#9）
        occupy(12, P1);
        occupy(13, P2);
        login.setId(DEALER);
        dealer.dutyClaim(SHOP, DEALER, dealer.dealerQrToken(SHOP, TABLE));
        Long roundId = dealer.roundStart(DEALER, TABLE, null).tournamentId();
        closeThrough(day);

        var submit = settleService.submit(DEALER, roundId, ranks(DEALER, P1, P2));
        assertTrue(submit.pendingApproval());
        String firstRevision = currentRevision(roundId);
        // 不直接结算：局保持进行中，draft 落 result_json，无任何积分/资产流水
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        var draft = settleService.currentDraft(roundId);
        assertNotNull(draft);
        assertEquals(BarDealerSettleService.DRAFT_KIND, draft.kind());
        assertEquals(DEALER, draft.dealerUserId());
        assertEquals(3, draft.ranks().size());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow", Integer.class));
        // Same-content retry returns the pending state without appending or replacing the draft.
        var retry = settleService.submit(DEALER, roundId, ranks(DEALER, P1, P2));
        assertTrue(retry.pendingApproval());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='SUBMITTED'",
                Integer.class, roundId));
        assertServiceException(() -> settleService.submit(DEALER, roundId, ranks(P1, DEALER, P2)),
                DEALER_SETTLE_REVISION_CONFLICT);
        assertEquals(DEALER, settleService.currentDraft(roundId).ranks().get(0).userId());
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));

        // 撤权关闭 duty，但不会清除已经进入审批队列的本人名次；店长仍可审批该草稿。
        dealerManage.bindingUpsert(SHOP, DEALER, ADMIN, "DEALER", 1);
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE user_id=?", Integer.class, DEALER));

        var result = settleService.approve(ADMIN, roundId, firstRevision);
        assertEquals(roundId, result.tournamentId());
        assertEquals(2, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        // 撤权后仍按唯一已提交草稿审批：工作人员第 1 名获得现有配置奖励。
        assertEquals(0, chipQty(P1));
        assertEquals(5, chipQty(DEALER));
        assertTrue(jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow WHERE biz_id=?", Integer.class, roundId) >= 3);
        assertNull(settleService.currentDraft(roundId)); // settle 引擎以名次数组覆写 result_json
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='APPROVED' AND actor_type='ADMIN' AND actor_id=? AND related_revision=?",
                Integer.class, roundId, ADMIN, firstRevision));
        // 审批后重放拒绝
        assertServiceException(() -> settleService.approve(ADMIN, roundId, firstRevision), TOURNAMENT_STATUS_INVALID);
    }

    @Test
    void revokedBindingWithLegacyActiveDutyCannotDirectSettleDealersOwnRank() {
        reward(1, "CHIP", 0, 20);
        occupy(11, DEALER);
        occupy(12, P1);
        occupy(13, P2);
        login.setId(DEALER);
        dealer.dutyClaim(SHOP, DEALER, dealer.dealerQrToken(SHOP, TABLE));
        Long roundId = dealer.roundStart(DEALER, TABLE, null).tournamentId();
        closeThrough(day);

        // Simulate the exact stale-duty state from BAR-001: revoked binding, old duty still active.
        jdbc.update("UPDATE bar_staff_binding SET status=1 WHERE shop_id=? AND user_id=? AND role_type='DEALER'", SHOP, DEALER);

        assertServiceException(() -> settleService.submit(DEALER, roundId, ranks(DEALER, P1, P2)), DEALER_NOT_BOUND);
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertNull(settleService.currentDraft(roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow", Integer.class));
    }

    @Test
    void settlementRejectsAfterDealerAdminAccountIsDisabled() {
        reward(1, "CHIP", 0, 20);
        Long roundId = roundReadyWithDealer();
        closeThrough(day);
        admins.getUser(ADMIN).setStatus(1);

        assertRejectedWithoutSettlement(roundId, DEALER_PERMISSION_DENIED);
    }

    @Test
    void settlementRejectsAfterDealerBindingChangesAdminAccount() {
        reward(1, "CHIP", 0, 20);
        Long roundId = roundReadyWithDealer();
        closeThrough(day);
        jdbc.update("UPDATE bar_staff_binding SET admin_user_id=9100 WHERE shop_id=? AND user_id=? AND role_type='DEALER'", SHOP, DEALER);

        assertRejectedWithoutSettlement(roundId, DEALER_PERMISSION_DENIED);
    }

    @Test
    void settlementRejectsAfterDealerAdminLosesShopScope() {
        reward(1, "CHIP", 0, 20);
        Long roundId = roundReadyWithDealer();
        closeThrough(day);
        when(access.getAdminShops()).thenReturn(Map.of(ADMIN, Set.of(1002L)));

        assertRejectedWithoutSettlement(roundId, DEALER_PERMISSION_DENIED);
    }

    @Test
    void settlementRejectsAfterDealerMemberIsDisabled() {
        reward(1, "CHIP", 0, 20);
        Long roundId = roundReadyWithDealer();
        closeThrough(day);
        var disabled = new MemberUserRespDTO();
        disabled.setId(DEALER);
        disabled.setStatus(1);
        when(members.getUser(DEALER)).thenReturn(disabled);

        assertRejectedWithoutSettlement(roundId, MEMBER_NOT_FOUND);
    }

    @Test
    void rejectPreservesDraftHistoryAndFreshRevisionCanBeApproved() {
        occupy(11, DEALER);
        occupy(12, P1);
        occupy(13, P2);
        occupy(14, P3);
        login.setId(DEALER);
        dealer.dutyClaim(SHOP, DEALER, dealer.dealerQrToken(SHOP, TABLE));
        Long roundId = dealer.roundStart(DEALER, TABLE, null).tournamentId();
        closeThrough(day);

        List<BarDealerSettleService.RankEntry> firstRanks = ranks(DEALER, P1, P2);
        assertTrue(settleService.submit(DEALER, roundId, firstRanks).pendingApproval());
        String firstRevision = currentRevision(roundId);
        var pending = dealer.roundCurrent(DEALER, TABLE);
        assertEquals(BarTournamentEventService.PENDING, pending.approvalState());
        assertEquals(firstRevision, pending.revision());
        assertEquals(firstRanks, pending.approvalRanks());
        BarTournamentDO adminPending = tournaments.selectById(roundId);
        settleService.populateApprovalInfo(adminPending);
        assertEquals(BarTournamentEventService.PENDING, adminPending.getApprovalState());
        assertEquals(firstRevision, adminPending.getRevision());
        settleService.reject(ADMIN, roundId, firstRevision);
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertNull(jdbc.queryForObject("SELECT result_json FROM bar_tournament WHERE id=?", String.class, roundId));
        assertNull(settleService.currentDraft(roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow", Integer.class));
        var rejected = dealer.roundCurrent(DEALER, TABLE);
        assertEquals(BarTournamentEventService.REJECTED_STATE, rejected.approvalState());
        assertEquals(firstRevision, rejected.revision());
        assertEquals(firstRanks, rejected.approvalRanks());
        BarTournamentDO adminRejected = tournaments.selectById(roundId);
        settleService.populateApprovalInfo(adminRejected);
        assertEquals(BarTournamentEventService.REJECTED_STATE, adminRejected.getApprovalState());
        assertEquals(firstRevision, adminRejected.getRevision());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='REJECTED' AND actor_type='ADMIN' AND actor_id=? AND related_revision=?",
                Integer.class, roundId, ADMIN, firstRevision));
        String rejectedSnapshot = jdbc.queryForObject(
                "SELECT snapshot_json FROM bar_tournament_event WHERE tournament_id=? AND event_type='REJECTED'",
                String.class, roundId);
        assertTrue(rejectedSnapshot.contains(String.valueOf(DEALER)));
        assertTrue(rejectedSnapshot.contains(String.valueOf(P1)));
        assertServiceException(() -> settleService.approve(ADMIN, roundId, firstRevision), DEALER_SETTLE_DRAFT_NOT_FOUND);
        assertServiceException(() -> settleService.reject(ADMIN, roundId, firstRevision), DEALER_SETTLE_DRAFT_NOT_FOUND);

        // Even identical ranks after rejection get a new revision; the old revision cannot approve it.
        assertTrue(settleService.submit(DEALER, roundId, firstRanks).pendingApproval());
        String secondRevision = currentRevision(roundId);
        assertNotEquals(firstRevision, secondRevision);
        assertServiceException(() -> settleService.approve(ADMIN, roundId, firstRevision),
                DEALER_SETTLE_REVISION_CONFLICT);
        assertServiceException(() -> settleService.reject(ADMIN, roundId, firstRevision),
                DEALER_SETTLE_REVISION_CONFLICT);
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='SUBMITTED'",
                Integer.class, roundId));
        settleService.approve(ADMIN, roundId, secondRevision);
        assertEquals(2, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertEquals(4, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=?",
                Integer.class, roundId));
    }

    @Test
    void legacyPendingDraftUsesFingerprintAndRemainsApprovable() {
        Long roundId = roundReadyWithDealer();
        closeThrough(day);
        List<BarDealerSettleService.RankEntry> legacyRanks = ranks(DEALER, P1, P2);
        assertTrue(settleService.submit(DEALER, roundId, legacyRanks).pendingApproval());

        // Simulate a pending draft that predates event history while keeping result_json unchanged.
        jdbc.update("DELETE FROM bar_tournament_event WHERE tournament_id=? AND event_type='SUBMITTED'", roundId);
        String legacyRevision = currentRevision(roundId);
        assertTrue(legacyRevision.startsWith("legacy:"));
        var current = dealer.roundCurrent(DEALER, TABLE);
        assertEquals(BarTournamentEventService.PENDING, current.approvalState());
        assertEquals(legacyRevision, current.revision());
        assertEquals(legacyRanks, current.approvalRanks());

        settleService.approve(ADMIN, roundId, legacyRevision);

        assertEquals(2, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='APPROVED' AND related_revision=?",
                Integer.class, roundId, legacyRevision));
    }

    @Test
    void approvalEventFailureRollsBackSettlementAndRewards() {
        reward(1, "CHIP", 0, 5);
        Long roundId = roundReadyWithDealer();
        closeThrough(day);
        var submissionFailureRanks = ranks(DEALER, P1, P2);
        doThrow(new IllegalStateException("synthetic event persistence failure"))
                .when(tournamentEvents).insert(any(BarTournamentEventDO.class));

        try {
            assertThrows(RuntimeException.class, () -> settleService.submit(DEALER, roundId, submissionFailureRanks));
        } finally {
            reset(tournamentEvents);
        }
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertNull(settleService.currentDraft(roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=?", Integer.class, roundId));

        assertTrue(settleService.submit(DEALER, roundId, submissionFailureRanks).pendingApproval());
        String revision = currentRevision(roundId);
        doThrow(new IllegalStateException("synthetic event persistence failure"))
                .when(tournamentEvents).insert(any(BarTournamentEventDO.class));

        try {
            assertThrows(RuntimeException.class, () -> settleService.reject(ADMIN, roundId, revision));
        } finally {
            reset(tournamentEvents);
        }
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertNotNull(settleService.currentDraft(roundId));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='SUBMITTED'",
                Integer.class, roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='REJECTED'",
                Integer.class, roundId));

        doThrow(new IllegalStateException("synthetic event persistence failure"))
                .when(tournamentEvents).insert(any(BarTournamentEventDO.class));
        try {
            assertThrows(RuntimeException.class, () -> settleService.approve(ADMIN, roundId, revision));
        } finally {
            reset(tournamentEvents);
        }

        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertNotNull(settleService.currentDraft(roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow WHERE biz_id=?", Integer.class, roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow WHERE biz_id=?", Integer.class, roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='APPROVED'",
                Integer.class, roundId));
    }

    // ---------------- ranks 校验拒绝 ----------------

    @Test
    void invalidRanksAndForeignPlayersRejected() {
        Long roundId = roundReady();
        closeThrough(day);

        assertServiceException(() -> settleService.submit(DEALER, roundId,
                List.of(new BarDealerSettleService.RankEntry(P1, 1), new BarDealerSettleService.RankEntry(P2, 2))),
                DEALER_SETTLE_RANKS_INVALID); // 缺席：必须恰好 3 条
        assertServiceException(() -> settleService.submit(DEALER, roundId, ranks(P1, P2, P1)),
                DEALER_SETTLE_RANKS_INVALID); // 用户重复
        assertServiceException(() -> settleService.submit(DEALER, roundId,
                List.of(new BarDealerSettleService.RankEntry(P1, 1), new BarDealerSettleService.RankEntry(P2, 1),
                        new BarDealerSettleService.RankEntry(P3, 3))), DEALER_SETTLE_RANKS_INVALID); // 名次重复
        assertServiceException(() -> settleService.submit(DEALER, roundId,
                List.of(new BarDealerSettleService.RankEntry(P1, 1), new BarDealerSettleService.RankEntry(P2, 2),
                        new BarDealerSettleService.RankEntry(P3, 4))), DEALER_SETTLE_RANKS_INVALID); // 名次越界
        assertServiceException(() -> settleService.submit(DEALER, roundId,
                List.of(new BarDealerSettleService.RankEntry(P1, 1), new BarDealerSettleService.RankEntry(P2, 2),
                        new BarDealerSettleService.RankEntry(99999L, 3))), DEALER_ROUND_PLAYER_NOT_FOUND); // 非局内玩家
        // 上述全部拒绝后：局未动、无流水
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow", Integer.class));
        // 合法提交仍可成功
        assertTrue(settleService.submit(DEALER, roundId, ranks(P1, P2, P3)).result().players().size() == 3);
    }

    // ---------------- 在岗 / 局状态守卫 ----------------

    @Test
    void settleGuardsOnDutyRoundStatusAndDraft() {
        Long roundId = roundReady();
        // 非在岗者提交拒绝
        login.setId(P1);
        assertServiceException(() -> settleService.submit(P1, roundId, ranks(P1, P2, P3)), DEALER_NOT_ON_DUTY_TABLE);
        login.setId(DEALER);
        // 局不存在的局
        assertServiceException(() -> settleService.submit(DEALER, 999L, ranks(P1, P2, P3)), TOURNAMENT_NOT_FOUND);
        assertServiceException(() -> settleService.approve(ADMIN, 999L, "missing"), TOURNAMENT_NOT_FOUND);
        assertServiceException(() -> settleService.reject(ADMIN, 999L, "missing"), TOURNAMENT_NOT_FOUND);
        // 局作废后拒绝
        jdbc.update("UPDATE bar_tournament SET status=3 WHERE id=?", roundId);
        assertServiceException(() -> settleService.submit(DEALER, roundId, ranks(P1, P2, P3)), TOURNAMENT_STATUS_INVALID);
        // 无草稿时审批/驳回拒绝
        jdbc.update("UPDATE bar_tournament SET status=1 WHERE id=?", roundId);
        jdbc.update("UPDATE bar_tournament SET result_json=NULL WHERE id=?", roundId);
        assertServiceException(() -> settleService.approve(ADMIN, roundId, "missing"), DEALER_SETTLE_DRAFT_NOT_FOUND);
        assertServiceException(() -> settleService.reject(ADMIN, roundId, "missing"), DEALER_SETTLE_DRAFT_NOT_FOUND);
        // result_json 是名次数组（非草稿 kind）时同样拒绝
        jdbc.update("UPDATE bar_tournament SET result_json='[]' WHERE id=?", roundId);
        assertServiceException(() -> settleService.approve(ADMIN, roundId, "missing"), DEALER_SETTLE_DRAFT_NOT_FOUND);
    }

    // ---------------- 奖励配置错误 → 整体回滚 ----------------

    @Test
    void badRewardRuleRollsBackWholeSettlement() {
        // 数量为 0 的规则
        reward(1, "CHIP", 0, 0);
        Long roundId = roundReady();
        closeThrough(day);
        assertServiceException(() -> settleService.submit(DEALER, roundId, ranks(P1, P2, P3)), DEALER_REWARD_RULE_INVALID);
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_member_asset", Integer.class));

        // 修复规则后重试成功
        jdbc.update("UPDATE bar_reward_rule SET asset_amount=5 WHERE shop_id=1001 AND `rank`=1");
        assertFalse(settleService.submit(DEALER, roundId, ranks(P1, P2, P3)).pendingApproval());
        assertEquals(2, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertEquals(5, chipQty(P1));
    }

    @Test
    void unknownAssetTypeAndTicketWithoutItemRejected() {
        reward(1, "BITCOIN", 0, 5);
        Long roundId = roundReady();
        closeThrough(day);
        assertServiceException(() -> settleService.submit(DEALER, roundId, ranks(P1, P2, P3)), DEALER_REWARD_RULE_INVALID);
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));

        jdbc.update("DELETE FROM bar_reward_rule");
        jdbc.update("INSERT INTO bar_reward_rule(shop_id,season_id,format_code,`rank`,asset_type,asset_item_id,asset_amount,status) "
                + "VALUES(1001,0,'ENTERTAINMENT',1,'TICKET',0,1,0)"); // TICKET 缺券种
        assertServiceException(() -> settleService.submit(DEALER, roundId, ranks(P1, P2, P3)), DEALER_REWARD_RULE_INVALID);
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, roundId));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow", Integer.class));
    }
}
