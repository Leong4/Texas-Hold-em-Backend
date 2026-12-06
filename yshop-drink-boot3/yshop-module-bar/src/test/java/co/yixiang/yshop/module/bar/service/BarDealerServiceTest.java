package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.framework.security.core.LoginUser;
import co.yixiang.yshop.framework.security.core.util.SecurityFrameworkUtils;
import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.dal.dataobject.BarRoundPlayerDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTournamentEventDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarTournamentEventMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarRoundPlayerMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarSeatMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarTableMapper;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.bar.service.engine.BarAdmissionQrToken;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import co.yixiang.yshop.module.bar.service.engine.BarDealerQrToken;
import co.yixiang.yshop.module.bar.service.engine.BarQrToken;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

/**
 * 工作人员域（B2a）H2 数据库测试：R2 桌码、在岗唯一、开局快照、下位释放、入局钩子。
 */
@Import({BarDealerService.class, BarRoundJoinService.class, BarAdmissionService.class, BarAssetService.class,
        BarDealerManageService.class, BarShopService.class, BarBattlesService.class, BarScoreService.class, BarSeasonService.class,
        BarTournamentEventService.class, ObjectMapper.class})
@TestPropertySource(properties = {
        "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:bardealer;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.datasource.username=${bar.audit.jdbc-user:sa}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.sql.init.mode=always", "yshop.bar.qr-secret=synthetic-dealer-unit-secret"})
@Sql(scripts = "/sql/bar_full_clean.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarDealerServiceTest extends BaseDbUnitTest {

    @Resource BarDealerService dealer;
    @Resource BarRoundJoinService roundJoin;
    @Resource BarAdmissionService admission;
    @Resource BarAssetService assets;
    @Resource BarDealerManageService dealerManage;
    @Resource BarShopService shops;
    @Resource BarBattlesService battles;
    @Resource BarSeasonService seasons;
    @Resource BarRoundPlayerMapper roundPlayers;
    @Resource BarSeatMapper seatMapper;
    @Resource BarTableMapper tableMapper;
    @Resource DataSource dataSource;
    @Resource PlatformTransactionManager transactionManager;
    @MockitoBean MemberUserApi members;
    @MockitoBean AdminUserApi admins;
    @MockitoBean PermissionApi permissions;
    @MockitoBean BarAccess access;
    @MockitoSpyBean BarTournamentEventMapper tournamentEvents;
    JdbcTemplate jdbc;
    MockedStatic<SecurityFrameworkUtils> security;
    LoginUser login;

    static final long SHOP = 1001L, TABLE = 1L, ADMIN = 9003L;
    static final String SECRET = "synthetic-dealer-unit-secret";

    @BeforeEach
    void setup() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'dealer shop',0),(1002,'other shop',0)");
        jdbc.update("INSERT INTO bar_table(id,shop_id,table_code,name,status) VALUES(1,1001,'T1','dealer table',0),(2,1001,'T2','second table',0)");
        for (int n = 1; n <= 9; n++) jdbc.update("INSERT INTO bar_seat(id,shop_id,table_id,seat_no,status) VALUES(?,1001,1,?,0)", 10 + n, n);
        jdbc.update("INSERT INTO bar_ticket_item(id,shop_id,name,denom_fen,status) VALUES(1,1001,'entrance',8800,0)");
        jdbc.update("INSERT INTO bar_score_rule(shop_id,season_id,format_code,format_name,seat_point,rebuy_point,first_point,second_point,third_point,first_win_point,status) "
                + "VALUES(1001,0,'ENTERTAINMENT','娱乐赛',1,0,3,2,1,1,0)");
        LocalDate day = BarBusinessDay.bizDateOf(LocalDateTime.now()).minusDays(1);
        seasons.createSeason(SHOP, "dealer season", day.minusDays(20).atTime(12, 0), day.plusDays(60).atTime(12, 0), 0, 0);
        bind(90001L, ADMIN);
        bind(90002L, ADMIN);
        bind(90003L, ADMIN);
        when(members.getUser(anyLong())).thenAnswer(call -> {
            var member = new MemberUserRespDTO();
            member.setId(call.getArgument(0));
            member.setNickname("玩家" + call.getArgument(0));
            member.setStatus(0);
            return member;
        });
        when(members.getUserMap(any())).thenAnswer(call -> {
            Map<Long, MemberUserRespDTO> map = new java.util.HashMap<>();
            for (Object id : (Iterable<?>) call.getArgument(0)) {
                var member = new MemberUserRespDTO();
                member.setId(((Number) id).longValue());
                member.setNickname("玩家" + id);
                member.setStatus(0);
                map.put(member.getId(), member);
            }
            return map;
        });
        var admin = new AdminUserRespDTO();
        admin.setId(ADMIN); admin.setStatus(0);
        when(admins.getUser(ADMIN)).thenReturn(admin);
        when(permissions.hasAnyPermissions(ADMIN, BarDealerService.DEALER_PERMISSION)).thenReturn(true);
        when(access.getAdminShops()).thenReturn(Map.of(ADMIN, Set.of(SHOP)));
        login = new LoginUser().setId(90001L).setUserType(UserTypeEnum.MEMBER.getValue());
        security = org.mockito.Mockito.mockStatic(SecurityFrameworkUtils.class);
        security.when(SecurityFrameworkUtils::getLoginUser).thenAnswer(ignored -> login);
        security.when(SecurityFrameworkUtils::getLoginUserId).thenAnswer(ignored -> login == null ? null : login.getId());
    }

    @AfterEach
    void close() { security.close(); }

    /** 录入一条启用的 DEALER 绑定 */
    private void bind(long userId, long adminUserId) {
        jdbc.update("INSERT INTO bar_staff_binding(shop_id,user_id,admin_user_id,role_type,status) VALUES(1001,?,?,'DEALER',0)", userId, adminUserId);
    }

    private BarDealerService.DutyVO claim(long userId, String token) {
        login.setId(userId);
        return dealer.dutyClaim(SHOP, userId, token);
    }

    private void occupy(long seatId, long userId) {
        jdbc.update("UPDATE bar_seat SET status=1, user_id=?, seat_time=NOW() WHERE id=?", userId, seatId);
        jdbc.update("UPDATE bar_table SET status=1 WHERE id=1"); // 与真实核销占座一致
    }

    private BarDealerService.RoundCurrentVO current(long dealerUserId, long tableId) {
        login.setId(dealerUserId);
        return dealer.roundCurrent(dealerUserId, tableId);
    }

    // ---------------- R2 桌码 ----------------

    @Test
    void r2TokenRoundTripAndTamperingRejected() {
        String token = dealer.dealerQrToken(SHOP, TABLE);
        var target = BarDealerQrToken.verify(SECRET, token);
        assertEquals(SHOP, target.shopId());
        assertEquals(TABLE, target.tableId());
        // 篡改签名拒绝
        String tampered = token.substring(0, token.length() - 1)
                + (token.endsWith("0") ? "1" : "0");
        assertThrows(BarQrToken.InvalidException.class, () -> BarDealerQrToken.verify(SECRET, tampered));
        assertThrows(BarQrToken.InvalidException.class, () -> BarDealerQrToken.verify("other-secret", token));
        // 顾客 R1 码不能当工作人员码用（前缀域分离）
        String r1 = BarAdmissionQrToken.sign(SECRET, SHOP, TABLE, "T1", 0);
        assertServiceException(() -> claim(90001L, r1), QR_TOKEN_INVALID);
        // 桌码与门店不符
        String foreign = BarDealerQrToken.sign(SECRET, 1002L, 2L);
        assertServiceException(() -> claim(90001L, foreign), QR_TOKEN_INVALID);
        // 非本店桌台
        String otherTable = BarDealerQrToken.sign(SECRET, SHOP, 99L);
        assertServiceException(() -> claim(90001L, otherTable), TABLE_NOT_FOUND);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty", Integer.class));
    }

    // ---------------- 在岗校验链 ----------------

    @Test
    void claimRequiresBindingPermissionAndWhitelist() {
        String token = dealer.dealerQrToken(SHOP, TABLE);
        jdbc.update("DELETE FROM bar_staff_binding WHERE user_id=90001");
        assertServiceException(() -> claim(90001L, token), DEALER_NOT_BOUND);
        bind(90001L, ADMIN);
        jdbc.update("UPDATE bar_staff_binding SET status=1 WHERE user_id=90001");
        assertServiceException(() -> claim(90001L, token), DEALER_NOT_BOUND);
        jdbc.update("UPDATE bar_staff_binding SET status=0 WHERE user_id=90001");
        when(permissions.hasAnyPermissions(ADMIN, BarDealerService.DEALER_PERMISSION)).thenReturn(false);
        assertServiceException(() -> claim(90001L, token), DEALER_PERMISSION_DENIED);
        when(permissions.hasAnyPermissions(ADMIN, BarDealerService.DEALER_PERMISSION)).thenReturn(true);
        when(access.getAdminShops()).thenReturn(Map.of()); // 不在门店白名单（无 super_admin 绕过）
        assertServiceException(() -> claim(90001L, token), DEALER_PERMISSION_DENIED);
        when(access.getAdminShops()).thenReturn(Map.of(ADMIN, Set.of(SHOP)));
        var duty = claim(90001L, token);
        assertEquals(TABLE, duty.tableId());
        assertEquals("T1", duty.tableCode());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty WHERE status=0", Integer.class));
    }

    @Test
    void sameTableSecondDealerAndSelfSecondTableRejected() {
        String token = dealer.dealerQrToken(SHOP, TABLE);
        claim(90001L, token);
        // 同桌第二人上岗拒绝（决策#3：换人须原在岗人员先离岗）
        String token2 = dealer.dealerQrToken(SHOP, TABLE);
        assertServiceException(() -> claim(90002L, token2), DEALER_DUTY_CONFLICT);
        // 同一工作人员已在岗，第二桌也拒绝（release 无参语义要求本人单处在岗）
        String otherTable = dealer.dealerQrToken(SHOP, 2L);
        assertServiceException(() -> claim(90001L, otherTable), DEALER_DUTY_CONFLICT);
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty WHERE status=0", Integer.class));
    }

    @Test
    void releaseThenReclaimLeavesDutyHistory() {
        String token = dealer.dealerQrToken(SHOP, TABLE);
        var first = claim(90001L, token);
        login.setId(90001L);
        dealer.dutyRelease(90001L);
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE id=?", Integer.class, first.id()));
        assertNotNull(jdbc.queryForObject("SELECT release_time FROM bar_dealer_duty WHERE id=?", LocalDateTime.class, first.id()));
        // 无在岗时离岗拒绝
        assertServiceException(() -> dealer.dutyRelease(90001L), DEALER_DUTY_NOT_FOUND);
        // 换工作人员：原工作人员离岗后新工作人员接手（duty 多行留痕）
        var second = claim(90002L, token);
        assertNotEquals(first.id(), second.id());
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty WHERE table_id=1", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty WHERE status=0 AND table_id=1", Integer.class));
        var current = dealer.dutyCurrent(90002L);
        assertNotNull(current);
        assertEquals(second.id(), current.id());
        login.setId(90001L);
        assertNull(dealer.dutyCurrent(90001L));
    }

    @Test
    void midRoundDealerHandoffClosesOldDutyUpdatesRoundAndAppendsOneEvent() {
        occupy(11, 90001L);
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null);
        long oldDutyId = round.dealerDutyId();

        var replacement = claim(90002L, dealer.dealerQrToken(SHOP, TABLE));

        assertNotEquals(oldDutyId, replacement.id());
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE id=?", Integer.class, oldDutyId));
        assertNotNull(jdbc.queryForObject("SELECT release_time FROM bar_dealer_duty WHERE id=?", LocalDateTime.class, oldDutyId));
        assertEquals(0, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE id=?", Integer.class, replacement.id()));
        assertEquals(replacement.id(), jdbc.queryForObject(
                "SELECT dealer_duty_id FROM bar_tournament WHERE id=?", Long.class, round.tournamentId()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty WHERE table_id=? AND status=0",
                Integer.class, TABLE));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='HANDOFF'",
                Integer.class, round.tournamentId()));
        var event = jdbc.queryForMap("SELECT actor_type,actor_id,from_duty_id,to_duty_id,snapshot_json FROM bar_tournament_event WHERE tournament_id=? AND event_type='HANDOFF'",
                round.tournamentId());
        assertEquals("MEMBER", event.get("actor_type"));
        assertEquals(90002L, ((Number) event.get("actor_id")).longValue());
        assertEquals(oldDutyId, ((Number) event.get("from_duty_id")).longValue());
        assertEquals(replacement.id(), ((Number) event.get("to_duty_id")).longValue());
        assertTrue(event.get("snapshot_json").toString().contains("90001"));
        assertTrue(event.get("snapshot_json").toString().contains("90002"));

        // A repeated scan by the current dealer is idempotent and does not duplicate history.
        var retry = claim(90002L, dealer.dealerQrToken(SHOP, TABLE));
        assertEquals(replacement.id(), retry.id());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='HANDOFF'",
                Integer.class, round.tournamentId()));
        assertServiceException(() -> current(90001L, TABLE), DEALER_NOT_ON_DUTY_TABLE);
    }

    @Test
    void revokedOpeningDealerCanBeReplacedWithoutReactivatingOldDuty() {
        occupy(11, 90001L);
        var originalDuty = claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null);

        dealerManage.bindingUpsert(SHOP, 90001L, ADMIN, "DEALER", 1);
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE id=?", Integer.class, originalDuty.id()));
        assertServiceException(() -> current(90001L, TABLE), DEALER_NOT_ON_DUTY_TABLE);

        var replacement = claim(90002L, dealer.dealerQrToken(SHOP, TABLE));
        assertEquals(replacement.id(), jdbc.queryForObject("SELECT dealer_duty_id FROM bar_tournament WHERE id=?",
                Long.class, round.tournamentId()));
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE id=?", Integer.class, originalDuty.id()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='HANDOFF' "
                + "AND from_duty_id=? AND to_duty_id=?", Integer.class, round.tournamentId(), originalDuty.id(), replacement.id()));
        assertEquals(round.tournamentId(), current(90002L, TABLE).round().tournamentId());
    }

    @Test
    void concurrentMidRoundHandoffsSerializeIntoAnAuditableChain() throws InterruptedException {
        occupy(11, 90001L);
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null);
        long openingDutyId = round.dealerDutyId();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(2);
        AtomicReference<Throwable> failureOne = new AtomicReference<>();
        AtomicReference<Throwable> failureTwo = new AtomicReference<>();

        Runnable handoffOne = () -> concurrentClaim(90002L, ready, start, finished, failureOne);
        Runnable handoffTwo = () -> concurrentClaim(90003L, ready, start, finished, failureTwo);
        Thread first = new Thread(handoffOne, "bar-handoff-one");
        Thread second = new Thread(handoffTwo, "bar-handoff-two");
        first.start();
        second.start();
        assertTrue(ready.await(5, TimeUnit.SECONDS), "both handoff requests should reach the start barrier");
        start.countDown();
        assertTrue(finished.await(10, TimeUnit.SECONDS), "both serialized handoffs should complete");
        first.join(1000);
        second.join(1000);

        assertNull(failureOne.get());
        assertNull(failureTwo.get());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty WHERE table_id=? AND status=0",
                Integer.class, TABLE));
        Long currentDutyId = jdbc.queryForObject("SELECT dealer_duty_id FROM bar_tournament WHERE id=?",
                Long.class, round.tournamentId());
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty WHERE id=? AND status=0",
                Integer.class, currentDutyId));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=? AND event_type='HANDOFF'",
                Integer.class, round.tournamentId()));
        Long firstTo = jdbc.queryForObject("SELECT to_duty_id FROM bar_tournament_event WHERE tournament_id=? "
                + "AND event_type='HANDOFF' ORDER BY id LIMIT 1", Long.class, round.tournamentId());
        Long secondFrom = jdbc.queryForObject("SELECT from_duty_id FROM bar_tournament_event WHERE tournament_id=? "
                + "AND event_type='HANDOFF' ORDER BY id LIMIT 1 OFFSET 1", Long.class, round.tournamentId());
        assertEquals(openingDutyId, jdbc.queryForObject("SELECT from_duty_id FROM bar_tournament_event "
                + "WHERE tournament_id=? AND event_type='HANDOFF' ORDER BY id LIMIT 1", Long.class, round.tournamentId()));
        assertEquals(firstTo, secondFrom);
        assertEquals(currentDutyId, jdbc.queryForObject("SELECT to_duty_id FROM bar_tournament_event "
                + "WHERE tournament_id=? AND event_type='HANDOFF' ORDER BY id DESC LIMIT 1", Long.class, round.tournamentId()));
    }

    @Test
    void handoffEventFailureRollsBackDutyAndRoundPointer() {
        occupy(11, 90001L);
        var originalDuty = claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null);
        doThrow(new IllegalStateException("synthetic event persistence failure"))
                .when(tournamentEvents).insert(any(BarTournamentEventDO.class));

        try {
            assertThrows(RuntimeException.class, () -> claim(90002L, dealer.dealerQrToken(SHOP, TABLE)));
        } finally {
            reset(tournamentEvents);
        }

        assertEquals(0, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE id=?", Integer.class, originalDuty.id()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty WHERE table_id=? AND status=0",
                Integer.class, TABLE));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty WHERE user_id=90002", Integer.class));
        assertEquals(originalDuty.id(), jdbc.queryForObject("SELECT dealer_duty_id FROM bar_tournament WHERE id=?",
                Long.class, round.tournamentId()));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament_event WHERE tournament_id=?",
                Integer.class, round.tournamentId()));
    }

    private void concurrentClaim(long userId, CountDownLatch ready, CountDownLatch start,
                                 CountDownLatch finished, AtomicReference<Throwable> failure) {
        try (MockedStatic<SecurityFrameworkUtils> workerSecurity = org.mockito.Mockito.mockStatic(SecurityFrameworkUtils.class)) {
            workerSecurity.when(SecurityFrameworkUtils::getLoginUser)
                    .thenReturn(new LoginUser().setId(userId).setUserType(UserTypeEnum.MEMBER.getValue()));
            workerSecurity.when(SecurityFrameworkUtils::getLoginUserId).thenReturn(userId);
            ready.countDown();
            if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("handoff test start timed out");
            dealer.dutyClaim(SHOP, userId, dealer.dealerQrToken(SHOP, TABLE));
        } catch (Throwable t) {
            failure.set(t);
        } finally {
            finished.countDown();
        }
    }

    // ---------------- 开局 ----------------

    @Test
    void roundStartSnapshotsOccupiedSeatsAsSeatPlayers() {
        battles.upsertTable(SHOP, TABLE, "T1", "dealer table", 9, null);
        occupy(11, 90001L);
        occupy(12, 90002L);
        occupy(19, 90003L); // Managed boundary seat 9 remains in the opening snapshot.
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null); // formatCode 为空 → ENTERTAINMENT
        assertNotNull(round.tournamentId());
        assertEquals("ENTERTAINMENT", round.formatCode());
        assertEquals(TABLE, round.tableId());
        assertNotNull(round.dealerDutyId());
        assertEquals(1, round.status());
        assertEquals(3, round.players().size());
        assertEquals(3, jdbc.queryForObject("SELECT COUNT(*) FROM bar_round_player WHERE tournament_id=? AND join_type='SEAT' AND status=0",
                Integer.class, round.tournamentId()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_round_player WHERE tournament_id=? AND seat_no=9 AND user_id=90003",
                Integer.class, round.tournamentId()));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_round_player WHERE user_id=90001 AND seat_no=1", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM bar_round_player WHERE user_id=90002 AND seat_no=2", Integer.class));
        assertEquals(TABLE, jdbc.queryForObject("SELECT table_id FROM bar_tournament WHERE id=?", Long.class, round.tournamentId()));
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_tournament WHERE id=?", Integer.class, round.tournamentId()));
        // 该桌已有进行中局，再开拒绝（决策#2 一桌一局）
        assertServiceException(() -> dealer.roundStart(90001L, TABLE, "ENTERTAINMENT"), DEALER_ROUND_EXISTS);
    }

    @Test
    void roundStartFailsClosedWhenAnOutOfRangeHistoricalSeatIsOccupied() {
        jdbc.update("INSERT INTO bar_seat(id,shop_id,table_id,seat_no,status,user_id) VALUES(30,1001,1,10,1,90002)");
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));

        assertServiceException(() -> dealer.roundStart(90001L, TABLE, null), TABLE_SEAT_RANGE_INVALID);
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_tournament WHERE table_id=? AND status=1",
                Integer.class, TABLE));
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_round_player", Integer.class));
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_seat WHERE id=30", Integer.class));
    }

    @Test
    void roundStartGuardsOnDutyExistingRoundAndDefaultFormat() {
        occupy(11, 90001L);
        // 无在岗开局拒绝
        assertServiceException(() -> dealer.roundStart(90001L, TABLE, "ENTERTAINMENT"), DEALER_NOT_ON_DUTY_TABLE);
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        // 非本人在岗桌拒绝
        assertServiceException(() -> dealer.roundStart(90001L, 2L, "ENTERTAINMENT"), DEALER_NOT_ON_DUTY_TABLE);
        // 默认赛制 ENTERTAINMENT 缺失 → 提示先在工作台配置
        jdbc.update("DELETE FROM bar_score_rule WHERE format_code='ENTERTAINMENT'");
        assertServiceException(() -> dealer.roundStart(90001L, TABLE, null), DEALER_FORMAT_NOT_FOUND);
        jdbc.update("INSERT INTO bar_score_rule(shop_id,season_id,format_code,format_name,seat_point,rebuy_point,first_point,second_point,third_point,first_win_point,status) "
                + "VALUES(1001,0,'ENTERTAINMENT','娱乐赛',1,0,3,2,1,1,0)");
        var round = dealer.roundStart(90001L, TABLE, null);
        // 非工作人员（未在岗者）开局被拒
        login.setId(90002L);
        assertServiceException(() -> dealer.roundStart(90002L, TABLE, null), DEALER_NOT_ON_DUTY_TABLE);
        assertEquals(round.tournamentId(), current(90001L, TABLE).round().tournamentId());
    }

    @Test
    void revokedBindingCannotUseExistingDutyForRoundActions() {
        occupy(11, 90001L);
        occupy(12, 90002L);
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null);

        // Simulate an externally revoked binding while a legacy active duty still exists.
        jdbc.update("UPDATE bar_staff_binding SET status=1 WHERE shop_id=? AND user_id=? AND role_type='DEALER'", SHOP, 90001L);

        assertServiceException(() -> current(90001L, TABLE), DEALER_NOT_BOUND);
        assertServiceException(() -> dealer.roundStart(90001L, TABLE, null), DEALER_NOT_BOUND);
        assertServiceException(() -> dealer.seatKick(90001L, round.tournamentId(), 90001L), DEALER_NOT_BOUND);
        assertEquals(0, jdbc.queryForObject("SELECT status FROM bar_round_player WHERE tournament_id=? AND user_id=90001", Integer.class, round.tournamentId()));
        assertEquals(0, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE user_id=90001", Integer.class));
    }

    @Test
    void permissionRevocationCannotUseExistingDutyForRoundActions() {
        occupy(11, 90001L);
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null);
        when(permissions.hasAnyPermissions(ADMIN, BarDealerService.DEALER_PERMISSION)).thenReturn(false);

        assertServiceException(() -> current(90001L, TABLE), DEALER_PERMISSION_DENIED);
        assertServiceException(() -> dealer.roundStart(90001L, TABLE, null), DEALER_PERMISSION_DENIED);
        assertServiceException(() -> dealer.seatKick(90001L, round.tournamentId(), 90001L), DEALER_PERMISSION_DENIED);
        assertEquals(0, jdbc.queryForObject("SELECT status FROM bar_round_player WHERE tournament_id=? AND user_id=90001", Integer.class, round.tournamentId()));
        assertEquals(0, jdbc.queryForObject("SELECT status FROM bar_dealer_duty WHERE user_id=90001", Integer.class));
    }

    @Test
    void bindingRevocationSerializesWithRoundReadOnShopLock() throws InterruptedException {
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        CountDownLatch revokeLockHeld = new CountDownLatch(1);
        CountDownLatch allowRevokeCommit = new CountDownLatch(1);
        CountDownLatch roundReadStarted = new CountDownLatch(1);
        CountDownLatch roundReadFinished = new CountDownLatch(1);
        AtomicReference<Throwable> revokeFailure = new AtomicReference<>();
        AtomicReference<Throwable> readFailure = new AtomicReference<>();
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        Thread revokeThread = new Thread(() -> {
            try {
                transaction.executeWithoutResult(status -> {
                    shops.lockShop(SHOP);
                    revokeLockHeld.countDown();
                    try {
                        if (!allowRevokeCommit.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("revoke test timed out");
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(e);
                    }
                    dealerManage.bindingUpsert(SHOP, 90001L, ADMIN, "DEALER", 1);
                });
            } catch (Throwable t) {
                revokeFailure.set(t);
            }
        }, "bar-binding-revoke");
        Thread roundReadThread = new Thread(() -> {
            try (MockedStatic<SecurityFrameworkUtils> workerSecurity = org.mockito.Mockito.mockStatic(SecurityFrameworkUtils.class)) {
                workerSecurity.when(SecurityFrameworkUtils::getLoginUser)
                        .thenReturn(new LoginUser().setId(90001L).setUserType(UserTypeEnum.MEMBER.getValue()));
                roundReadStarted.countDown();
                dealer.roundCurrent(90001L, TABLE);
            } catch (Throwable t) {
                readFailure.set(t);
            } finally {
                roundReadFinished.countDown();
            }
        }, "bar-round-read");

        try {
            revokeThread.start();
            assertTrue(revokeLockHeld.await(5, TimeUnit.SECONDS), "revocation transaction should hold the shop lock");
            roundReadThread.start();
            assertTrue(roundReadStarted.await(5, TimeUnit.SECONDS), "round read should start");
            assertFalse(roundReadFinished.await(200, TimeUnit.MILLISECONDS), "round read must wait for revocation commit");
        } finally {
            allowRevokeCommit.countDown();
            revokeThread.join(5000);
            roundReadThread.join(5000);
        }

        assertFalse(revokeThread.isAlive(), "revocation transaction should finish");
        assertFalse(roundReadThread.isAlive(), "round read should finish");
        assertNull(revokeFailure.get(), "revocation transaction should commit");
        assertInstanceOf(ServiceException.class, readFailure.get());
        assertEquals(DEALER_NOT_ON_DUTY_TABLE.getCode(), ((ServiceException) readFailure.get()).getCode());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_dealer_duty WHERE user_id=90001 AND status=0", Integer.class));
    }

    // ---------------- 开局赛制下拉 ----------------

    @Test
    void listFormatsReturnsDedupSortedEnabledRulesForBoundDealer() {
        Long seasonId = seasons.currentSeason(SHOP).getId();
        // 当前赛季覆盖行（与 season 0 的 ENTERTAINMENT 同名 → 去重取赛季行，同开局取数优先级）
        jdbc.update("INSERT INTO bar_score_rule(shop_id,season_id,format_code,format_name,seat_point,rebuy_point,first_point,second_point,third_point,first_win_point,status) "
                + "VALUES(1001,?,'ENTERTAINMENT','娱乐赛-赛季',1,0,3,2,1,1,0)", seasonId);
        jdbc.update("INSERT INTO bar_score_rule(shop_id,season_id,format_code,format_name,seat_point,rebuy_point,first_point,second_point,third_point,first_win_point,status) "
                + "VALUES(1001,0,'TOURNAMENT','锦标赛',1,0,5,3,2,1,0)");
        jdbc.update("INSERT INTO bar_score_rule(shop_id,season_id,format_code,format_name,seat_point,rebuy_point,first_point,second_point,third_point,first_win_point,status) "
                + "VALUES(1001,0,'DISABLED_F','停用赛制',1,0,3,2,1,1,1)"); // 停用不返回
        jdbc.update("INSERT INTO bar_score_rule(shop_id,season_id,format_code,format_name,seat_point,rebuy_point,first_point,second_point,third_point,first_win_point,status) "
                + "VALUES(1002,0,'OTHER_SHOP','他店赛制',1,0,3,2,1,1,0)"); // 他店不返回
        login.setId(90001L);
        var formats = dealer.listDealerFormats(SHOP, 90001L);
        assertEquals(List.of("ENTERTAINMENT", "TOURNAMENT"),
                formats.stream().map(BarDealerService.DealerFormatVO::formatCode).toList());
        assertEquals("娱乐赛-赛季", formats.get(0).formatName());
        assertEquals("锦标赛", formats.get(1).formatName());
    }

    @Test
    void listFormatsRejectsDealerWithoutEnabledBinding() {
        login.setId(90009L);
        // 未绑定 DEALER 拒绝
        assertServiceException(() -> dealer.listDealerFormats(SHOP, 90009L), DEALER_NOT_BOUND);
        // 绑定已停用（status=1）拒绝
        jdbc.update("UPDATE bar_staff_binding SET status=1 WHERE user_id=90001");
        login.setId(90001L);
        assertServiceException(() -> dealer.listDealerFormats(SHOP, 90001L), DEALER_NOT_BOUND);
        // 本店有绑定、他店无绑定拒绝
        jdbc.update("UPDATE bar_staff_binding SET status=0 WHERE user_id=90001");
        assertServiceException(() -> dealer.listDealerFormats(1002L, 90001L), DEALER_NOT_BOUND);
    }

    @Test
    void listFormatsReturnsEmptyWhenShopHasNoEnabledRules() {
        jdbc.update("DELETE FROM bar_score_rule WHERE shop_id=1001");
        login.setId(90001L);
        assertTrue(dealer.listDealerFormats(SHOP, 90001L).isEmpty());
    }

    // ---------------- 下位 ----------------

    @Test
    void kickMarksPlayerOutReleasesSeatAndIdlesEmptyTable() {
        occupy(11, 90001L);
        occupy(12, 90002L);
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null);
        login.setId(90001L);
        dealer.seatKick(90001L, round.tournamentId(), 90001L);
        // 目标出局 + 座位释放 + 桌台仍使用中（另一座有人）
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_round_player WHERE tournament_id=? AND user_id=90001",
                Integer.class, round.tournamentId()));
        assertNotNull(jdbc.queryForObject("SELECT elim_time FROM bar_round_player WHERE tournament_id=? AND user_id=90001",
                LocalDateTime.class, round.tournamentId()));
        assertEquals(0, jdbc.queryForObject("SELECT status FROM bar_seat WHERE id=11", Integer.class));
        assertNull(jdbc.queryForObject("SELECT user_id FROM bar_seat WHERE id=11", Long.class));
        assertEquals(1, jdbc.queryForObject("SELECT status FROM bar_table WHERE id=1", Integer.class));
        // 重复下位拒绝（防重）
        assertServiceException(() -> dealer.seatKick(90001L, round.tournamentId(), 90001L), DEALER_ROUND_PLAYER_NOT_FOUND);
        // 不在局内的人拒绝
        assertServiceException(() -> dealer.seatKick(90001L, round.tournamentId(), 90003L), DEALER_ROUND_PLAYER_NOT_FOUND);
        // 最后一人下位后桌台恢复空闲
        dealer.seatKick(90001L, round.tournamentId(), 90002L);
        assertEquals(0, jdbc.queryForObject("SELECT status FROM bar_seat WHERE id=12", Integer.class));
        assertEquals(0, jdbc.queryForObject("SELECT status FROM bar_table WHERE id=1", Integer.class));
    }

    @Test
    void kickGuardsOnDutyRoundStatusAndTable() {
        occupy(11, 90001L);
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null);
        // 非本桌在岗工作人员不能踢（90002 未在岗）
        login.setId(90002L);
        assertServiceException(() -> dealer.seatKick(90002L, round.tournamentId(), 90001L), DEALER_NOT_ON_DUTY_TABLE);
        // 局不在进行中（作废）拒绝
        jdbc.update("UPDATE bar_tournament SET status=3 WHERE id=?", round.tournamentId());
        login.setId(90001L);
        assertServiceException(() -> dealer.seatKick(90001L, round.tournamentId(), 90001L), TOURNAMENT_STATUS_INVALID);
        // 不存在的局
        assertServiceException(() -> dealer.seatKick(90001L, 999L, 90001L), TOURNAMENT_NOT_FOUND);
    }

    // ---------------- 入局钩子（claim 复用路径） ----------------

    @Test
    void seatClaimDuringActiveRoundJoinsAsRevivalAndRejoinsReuseRow() {
        occupy(11, 90001L);
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null);
        // 新客（工作人员本人亦可，决策#9）核销券占座 → 自动入局 REVIVAL
        assets.change(SHOP, 90002L, BarAssetType.TICKET, 1L, 1, "GRANT", null, "fixture");
        String r1 = admission.longLivedToken(SHOP, TABLE, 0);
        login.setId(90002L);
        var receipt = admission.claim(SHOP, 90002L, "T1", 0, 1L, "admission_hook_unit_00000000000001", r1);
        assertTrue(receipt.active());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM bar_round_player WHERE tournament_id=? AND user_id=90002 AND join_type='REVIVAL' AND status=0",
                Integer.class, round.tournamentId()));
        assertEquals(2, roundPlayers.selectCount(
                new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<BarRoundPlayerDO>()
                        .eq(BarRoundPlayerDO::getTournamentId, round.tournamentId())));
        Long firstFlow = jdbc.queryForObject("SELECT id FROM bar_asset_flow "
                        + "WHERE shop_id=? AND user_id=90002 AND biz_type='SEAT_CLAIM'",
                Long.class, SHOP);
        assertNotNull(firstFlow);
        assertEquals(firstFlow, jdbc.queryForObject("SELECT buy_ticket_flow_id FROM bar_round_player "
                + "WHERE tournament_id=? AND user_id=90002", Long.class, round.tournamentId()));
        assertNull(jdbc.queryForObject("SELECT buy_ticket_flow_id FROM bar_round_player "
                + "WHERE tournament_id=? AND user_id=90001", Long.class, round.tournamentId()),
                "opening-seat snapshot does not invent a mid-round ticket receipt");
        // 下位后再次占座：复用同一行复位在场（uk_round_user 单行）；下位由在岗工作人员操作
        login.setId(90001L);
        dealer.seatKick(90001L, round.tournamentId(), 90002L);
        assets.change(SHOP, 90002L, BarAssetType.TICKET, 1L, 1, "GRANT", null, "fixture2");
        var receipt2 = admission.claim(SHOP, 90002L, "T1", 0, 1L, "admission_hook_unit_00000000000002", r1);
        assertTrue(receipt2.active());
        assertEquals(1, jdbc.queryForObject(
                "SELECT COUNT(*) FROM bar_round_player WHERE tournament_id=? AND user_id=90002",
                Integer.class, round.tournamentId()));
        assertEquals(0, jdbc.queryForObject(
                "SELECT status FROM bar_round_player WHERE tournament_id=? AND user_id=90002",
                Integer.class, round.tournamentId()));
        Long secondFlow = jdbc.queryForObject("SELECT MAX(id) FROM bar_asset_flow "
                + "WHERE shop_id=? AND user_id=90002 AND biz_type='SEAT_CLAIM'", Long.class, SHOP);
        assertNotEquals(firstFlow, secondFlow);
        assertEquals(secondFlow, jdbc.queryForObject("SELECT buy_ticket_flow_id FROM bar_round_player "
                + "WHERE tournament_id=? AND user_id=90002", Long.class, round.tournamentId()));
        admission.claim(SHOP, 90002L, "T1", 0, 1L, "admission_hook_unit_00000000000001", r1);
        assertEquals(secondFlow, jdbc.queryForObject("SELECT buy_ticket_flow_id FROM bar_round_player "
                + "WHERE tournament_id=? AND user_id=90002", Long.class, round.tournamentId()),
                "replaying an old admission must not replace the current receipt link");
    }

    @Test
    void seatClaimWithoutActiveRoundDoesNotCreatePlayer() {
        assets.change(SHOP, 90001L, BarAssetType.TICKET, 1L, 1, "GRANT", null, "fixture");
        String r1 = admission.longLivedToken(SHOP, TABLE, 0);
        login.setId(90001L);
        var receipt = admission.claim(SHOP, 90001L, "T1", 0, 1L, "admission_hook_unit_00000000000003", r1);
        assertTrue(receipt.active());
        assertEquals(0, jdbc.queryForObject("SELECT COUNT(*) FROM bar_round_player", Integer.class));
    }

    // ---------------- 局内看板 ----------------

    @Test
    void roundCurrentShowsPlayersTableAndNullRoundWhenIdle() {
        occupy(11, 90001L);
        occupy(12, 90002L);
        claim(90001L, dealer.dealerQrToken(SHOP, TABLE));
        var round = dealer.roundStart(90001L, TABLE, null);
        dealer.seatKick(90001L, round.tournamentId(), 90002L);
        login.setId(90001L);
        var view = dealer.roundCurrent(90001L, TABLE);
        assertNotNull(view.round());
        assertEquals(round.tournamentId(), view.round().tournamentId());
        assertEquals(2, view.players().size());
        var eliminated = view.players().stream().filter(p -> p.userId() == 90002L).findFirst().orElseThrow();
        assertEquals(1, eliminated.status());
        assertNotNull(eliminated.elimTime());
        assertEquals("玩家90002", eliminated.nickname());
        assertEquals(9, view.table().seats().size()); // 桌位视图返回全部 9 座（含空座）
        claim(90002L, dealer.dealerQrToken(SHOP, 2L)); // 工作人员 B 上岗桌 2（本人单处在岗互不冲突）
        var view2 = current(90002L, 2L); // 未开局桌：round 为 null 但桌位可见
        assertNull(view2.round());
        assertTrue(view2.players().isEmpty());
        assertNotNull(view2.table());
    }
}
