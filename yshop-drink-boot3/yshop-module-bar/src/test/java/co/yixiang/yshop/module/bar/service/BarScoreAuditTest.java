package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.dal.dataobject.*;
import co.yixiang.yshop.module.bar.dal.mysql.*;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.*;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

@Import({BarScoreService.class,BarSeasonService.class,BarAssetService.class,BarShopService.class,BarBattlesService.class,BarRankService.class,ObjectMapper.class})
@TestPropertySource(properties={"spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:barscore;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.datasource.username=${bar.audit.jdbc-user:sa}","spring.sql.init.mode=always",
        "yshop.bar.qr-secret=synthetic-only-for-isolated-tests-20261013",
        "bar.scan.require-ticket=false"}) // Explicit legacy opt-out; default gate is covered by admission tests.
@Sql(scripts="/sql/bar_full_clean.sql",executionPhase=Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarScoreAuditTest extends BaseDbUnitTest {
    @Resource BarScoreService scores;
    @Resource BarBattlesService battles;
    @Resource BarRankService rankings;
    @Resource BarSeasonService seasons;
    @Resource BarAssetService assets;
    @Resource BarScoreFlowMapper flows;
    @Resource BarRankScoreMapper ranks;
    @Resource BarTournamentMapper tournaments;
    @Resource javax.sql.DataSource dataSource;
    JdbcTemplate jdbc;
    @MockitoBean MemberUserApi members;
    static final long SHOP=1001,USER=90001;
    LocalDate day;Long season;
    @BeforeEach void setup(){
        jdbc=new JdbcTemplate(dataSource);
        when(members.getUser(anyLong())).thenAnswer(i->{var m=new MemberUserRespDTO();m.setId(i.getArgument(0));m.setStatus(0);m.setNickname("audit member");return m;});
        day=co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.bizDateOf(LocalDateTime.now()).minusDays(1);
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'audit',0)");
        jdbc.update("INSERT INTO bar_ticket_item(id,shop_id,name,denom_fen,status) VALUES(1,1001,'platinum',8800,0)");
        jdbc.update("INSERT INTO bar_score_rule(shop_id,season_id,format_code,format_name,seat_point,rebuy_point,first_point,second_point,third_point,first_win_point,status) VALUES(1001,0,'P','audit',1,1,15,10,5,5,0)");
        season=seasons.createSeason(SHOP,"audit",day.minusDays(20).atTime(12,0),day.plusDays(60).atTime(12,0),0,0);
        assertTrue(org.springframework.aop.support.AopUtils.isAopProxy(scores));
    }
    long game(LocalDate d,int hour){return scores.createTournament(SHOP,"P","audit",d.atTime(hour,0));}
    long settle(long id,Integer rank){
        var t=scores.getTournament(id);LocalDate d=co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.bizDateOf(t.getStartTime());
        closeThrough(d.minusDays(1));
        return scores.settle(id,List.of(new BarScoreService.SettleItem(USER,1,0,rank))).totalPoints();}
    int adjust(int delta,String reason){
        var s=seasons.getSeason(SHOP,season);
        LocalDate d=co.yixiang.yshop.module.bar.service.engine.BarBusinessDay.bizDateOf(LocalDateTime.now());
        if(d.isAfter(s.getEndTime().toLocalDate().minusDays(1)))d=s.getEndTime().toLocalDate().minusDays(1);
        closeThrough(d.minusDays(1));return scores.adjustScore(SHOP,USER,season,delta,reason);
    }
    int closeThrough(LocalDate target){
        int result=0;
        for(LocalDate d=day.minusDays(20);!d.isAfter(target);d=d.plusDays(1))result=scores.dailyAbsentSettle(SHOP,d);
        return result;
    }
    int score(){return jdbc.queryForObject("SELECT score FROM bar_rank_score WHERE shop_id=1001 AND user_id=90001 AND season_id=?",Integer.class,season);}

    void seedSeats(){
        jdbc.update("INSERT INTO bar_table(id,shop_id,table_code,name,status) VALUES(1,1001,'T1','audit',0)");
        for(int n=1;n<=9;n++)jdbc.update("INSERT INTO bar_seat(shop_id,table_id,seat_no,status) VALUES(1001,1,?,0)",n);
    }
    @Test void thirtyMembersTakeExactlyNineSeats() throws Exception {
        seedSeats();String token=battles.qrToken(SHOP,1L);var pool=Executors.newFixedThreadPool(30);var start=new CountDownLatch(1);
        try{
            List<Future<Boolean>> results=new ArrayList<>();
            for(int n=0;n<30;n++){long user=USER+n;results.add(pool.submit(()->{start.await();try{battles.scanJoin(SHOP,user,token);return true;}
                catch(co.yixiang.yshop.framework.common.exception.ServiceException e){assertEquals(SEAT_FULL.getCode(),e.getCode());return false;}}));}
            start.countDown();int success=0;for(var result:results)if(result.get(30,TimeUnit.SECONDS))success++;
            assertEquals(9,success);assertEquals(9,jdbc.queryForObject("SELECT COUNT(DISTINCT user_id) FROM bar_seat WHERE status=1",Integer.class));
        }finally{pool.shutdownNow();}
    }
    @Test void duplicateScanReusesSeatAndLastLeaveResetsTable() throws Exception {
        seedSeats();String token=battles.qrToken(SHOP,1L);var pool=Executors.newFixedThreadPool(2);
        try{
            var a=pool.submit(()->battles.scanJoin(SHOP,USER,token));var b=pool.submit(()->battles.scanJoin(SHOP,USER,token));
            assertEquals(a.get(10,TimeUnit.SECONDS).seatNo(),b.get(10,TimeUnit.SECONDS).seatNo());
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM bar_seat WHERE status=1",Integer.class));
            battles.leave(SHOP,USER,1L,a.get().seatNo());assertEquals(0,battles.table(SHOP,1L).status());
        }finally{pool.shutdownNow();}
    }
    @Test void concurrentAssetRequestOnlyPostsOnce() throws Exception {
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{
            Callable<Long> call=()->{start.await();return assets.changeOnce(SHOP,USER,co.yixiang.yshop.module.bar.enums.BarAssetType.DRINK_CARD,0L,15,"ADJUST",null,"audit","same-request");};
            var a=pool.submit(call);var b=pool.submit(call);start.countDown();assertEquals(15L,a.get(10,TimeUnit.SECONDS));assertEquals(15L,b.get(10,TimeUnit.SECONDS));
            assertEquals(15L,assets.wallet(SHOP,USER).drinkCardTenths);
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM bar_asset_flow",Integer.class));
        }finally{pool.shutdownNow();}
    }
    @Test void myRankMatchesPagedRankingAcrossAllPeriods(){
        adjust(20,"user one");scores.adjustScore(SHOP,90002L,season,20,"user two");
        for(String period:List.of("total","week","month")){
            var page=rankings.rankings(SHOP,"tier",period,new co.yixiang.yshop.framework.common.pojo.PageParam());
            assertEquals(2,page.getTotal());
            for(var entry:page.getList())assertEquals(entry.rank(),rankings.myRank(SHOP,entry.userId(),"tier",period).rank());
        }
    }
    @Test void zeroDeltaWindowRowsUseUserIdForPageAndMyRankOrder(){
        for(long user=90001L;user<=90003L;user++){
            jdbc.update("INSERT INTO bar_score_flow(shop_id,user_id,season_id,delta,after_score,requested_delta,biz_type,biz_id,reason,biz_date) "
                            + "VALUES(?,?,?,?,?,?,?,?,?,?)",
                    SHOP,user,season,0,0,0,"ADJUST",user,"zero delta",day);
        }
        List<Long> expected=List.of(90001L,90002L,90003L);
        for(String period:List.of("week","month")){
            for(int index=0;index<expected.size();index++){
                var pageParam=new co.yixiang.yshop.framework.common.pojo.PageParam();
                pageParam.setPageNo(index / 2 + 1);pageParam.setPageSize(2);
                var page=rankings.rankings(SHOP,"tier",period,pageParam);
                assertEquals(expected.size(),page.getTotal());
                var entry=page.getList().get(index % 2);
                assertEquals(expected.get(index),entry.userId());
                assertEquals(index + 1,entry.rank());
                var mine=rankings.myRank(SHOP,entry.userId(),"tier",period);
                assertEquals(entry.rank(),mine.rank());
                assertEquals(0L,mine.value());
            }
        }
    }
    @Test void giftUnitsCrossingsReentryAndMaxTier(){
        assertEquals(170,adjust(170,"audit"));
        assertEquals(30L,assets.wallet(SHOP,USER).drinkCardTenths);
        adjust(-100,"drop");adjust(100,"recover");
        assertEquals(30L,assets.wallet(SHOP,USER).drinkCardTenths);
        adjust(600,"max");
        assertEquals(190L,assets.wallet(SHOP,USER).drinkCardTenths);
        var my=(Map<?,?>)scores.rankCenter(SHOP,USER).get("my");assertNull(my.get("nextThreshold"));assertEquals(true,my.get("isMaxTier"));
    }
    @Test void missingDayBreaksPlayStreakAndDailyRewardOnlyOnce(){
        long a=game(day.minusDays(2),13),b=game(day,13),c=game(day,14),d=game(day.plusDays(1),12);
        assertEquals(1,settle(a,null));assertEquals(1,settle(b,null));assertEquals(1,settle(c,null));
        // Next day is already completed relative to the real clock; noon avoids a future-time assumption.
        assertEquals(6,settle(d,null));
        long e=game(day.plusDays(1),12);assertEquals(1,settle(e,null));
    }
    @Test void topThreeBreaksOnLossAndOnBusinessDay(){
        long a=game(day,13),b=game(day,14),c=game(day,15),d=game(day,16),e=game(day.plusDays(1),12);
        assertEquals(21,settle(a,1));assertEquals(21,settle(b,1));assertEquals(1,settle(c,null));assertEquals(16,settle(d,1));
        assertEquals(26,settle(e,1)); // 16 base +5 first win +5 consecutive play; no top3 reward across days.
    }
    @Test void scoreRecordsAndJourneyReconcileAndClamp(){
        long t=game(day,13);assertEquals(21,settle(t,1));
        var journey=scores.journey(SHOP,USER,season);assertEquals(21,journey.get(0).delta());assertEquals(21,journey.get(0).afterScore());
        adjust(-30,"clamp");assertEquals(0,score());
        assertEquals(0,jdbc.queryForObject("SELECT SUM(delta) FROM bar_score_flow WHERE user_id=90001",Integer.class));
        assertEquals(-30,jdbc.queryForObject("SELECT requested_delta FROM bar_score_flow WHERE biz_type='ADJUST'",Integer.class));
        assertEquals(-21,jdbc.queryForObject("SELECT delta FROM bar_score_flow WHERE biz_type='ADJUST'",Integer.class));
        assertEquals(16,jdbc.queryForObject("SELECT after_score FROM bar_score_flow WHERE biz_type='SETTLE'",Integer.class));
    }
    @Test void absenceReplayIsIdempotentAndUsesAppliedDelta(){
        jdbc.update("UPDATE bar_score_rule SET seat_point=3");settle(game(day.minusDays(4),13),null);
        assertEquals(1,closeThrough(day));assertEquals(0,score());assertEquals(0,closeThrough(day));
        assertEquals(-3,jdbc.queryForObject("SELECT delta FROM bar_score_flow WHERE biz_type='PENALTY'",Integer.class));
        assertEquals(-5,jdbc.queryForObject("SELECT requested_delta FROM bar_score_flow WHERE biz_type='PENALTY'",Integer.class));
        assertThrows(RuntimeException.class,()->scores.dailyAbsentSettle(SHOP,day.plusDays(2)));
    }
    @Test void concurrentSettlementOnlyOneCommits() throws Exception {
        long id=game(day,13);closeThrough(day.minusDays(1));var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{
            Callable<Boolean> call=()->{start.await();try{scores.settle(id,List.of(new BarScoreService.SettleItem(USER,1,0,1)));return true;}catch(co.yixiang.yshop.framework.common.exception.ServiceException e){return false;}};
            var a=pool.submit(call);var b=pool.submit(call);start.countDown();
            assertNotEquals(a.get(10,TimeUnit.SECONDS),b.get(10,TimeUnit.SECONDS));assertEquals(21,score());
            assertEquals(1,jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow WHERE biz_type='SETTLE'",Integer.class));
        }finally{pool.shutdownNow();}
    }
    @Test void concurrentAdjustmentsIssueGiftOnce() throws Exception {
        closeThrough(day);
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try{
            Callable<Integer> call=()->{start.await();return scores.adjustScore(SHOP,USER,season,70,"audit");};
            var a=pool.submit(call);var b=pool.submit(call);start.countDown();a.get(10,TimeUnit.SECONDS);b.get(10,TimeUnit.SECONDS);
            assertEquals(140,score());assertEquals(30L,assets.wallet(SHOP,USER).drinkCardTenths);
        }finally{pool.shutdownNow();}
    }
    @Test void lateAndInvalidResultsAreRejectedBeforeAnyWrites(){
        long a=game(day,13),b=game(day,14);
        assertThrows(RuntimeException.class,()->scores.settle(b,List.of(new BarScoreService.SettleItem(USER,1,0,1))));assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow",Integer.class));
        closeThrough(day.minusDays(1));
        assertThrows(RuntimeException.class,()->scores.settle(a,List.of(new BarScoreService.SettleItem(USER,1,0,1),new BarScoreService.SettleItem(90002L,1,0,1))));
        assertEquals(21,settle(a,1));assertThrows(RuntimeException.class,()->game(day.minusDays(1),13));
    }
    @Test void seasonsDoNotOverlapAndCrossShopAdjustIsRejected(){
        assertThrows(RuntimeException.class,()->seasons.createSeason(SHOP,"overlap",day.atTime(12,0),day.plusDays(5).atTime(12,0),0,0));
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1002,'other',0)");
        assertThrows(RuntimeException.class,()->scores.adjustScore(1002L,USER,season,10,"bad link"));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM bar_rank_score",Integer.class));
    }
    @Test void earlierMatchCannotBeInsertedAfterAbsenceSettlement(){
        settle(game(day.minusDays(4),13),null);
        assertEquals(1,closeThrough(day));
        assertThrows(RuntimeException.class,()->game(day.minusDays(2),13));
    }
    @Test void earlierAbsenceCannotBeFirstSettledAfterLaterMatch(){
        settle(game(day.minusDays(4),13),null);long later=game(day.plusDays(1),12);
        assertServiceException(()->scores.settle(later,List.of(new BarScoreService.SettleItem(USER,1,0,1))),OUT_OF_ORDER);
        assertEquals(21,settle(later,1));assertEquals(0,closeThrough(day));
    }
    @Test void earlierAbsenceCannotFollowLaterManualAdjustment(){
        settle(game(day.minusDays(4),13),null);
        assertServiceException(()->scores.adjustScore(SHOP,USER,season,100,"later manual correction"),OUT_OF_ORDER);
        adjust(100,"later manual correction");assertEquals(100,score());assertEquals(0,closeThrough(day));
    }
    @Test void giftFailureRollsBackScoreAssetsAndFlows(){
        jdbc.update("DELETE FROM bar_ticket_item");
        assertServiceException(()->adjust(770,"missing ticket definition"),TICKET_NOT_FOUND);
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM bar_rank_score",Integer.class));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM bar_member_asset",Integer.class));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM bar_score_flow",Integer.class));
    }
    @Test void cannotSkipAnUnclosedBusinessDay(){
        assertThrows(RuntimeException.class,()->scores.dailyAbsentSettle(SHOP,day));
        assertEquals(0,jdbc.queryForObject("SELECT COUNT(*) FROM bar_day_close",Integer.class));
        assertEquals(0,closeThrough(day));
    }
    @Test void dayCloseWithoutPenaltyStillRejectsLateAttendance(){
        assertEquals(0,closeThrough(day));
        assertThrows(RuntimeException.class,()->game(day,13));assertEquals(0,closeThrough(day));
    }
    @Test void inheritedFutureSeasonRequiresFinalSourceAndCannotBeScheduledEarly(){
        assertThrows(RuntimeException.class,()->seasons.createSeason(SHOP,"future inherited",day.plusDays(60).atTime(12,0),day.plusDays(90).atTime(12,0),50,200));
    }
    @Test void inheritedSeasonUsesEndedTimeAndStartsFreshStreak(){
        LocalDateTime boundary=day.minusDays(10).atTime(12,0);
        jdbc.update("UPDATE bar_season SET start_time=?,end_time=? WHERE id=?",day.minusDays(20).atTime(12,0),boundary,season);
        adjust(100,"old score");
        for(LocalDate d=day.minusDays(20);d.isBefore(boundary.toLocalDate());d=d.plusDays(1))scores.dailyAbsentSettle(SHOP,d);
        long next=seasons.createSeason(SHOP,"next",boundary,day.plusDays(60).atTime(12,0),50,200);
        assertEquals(50,jdbc.queryForObject("SELECT score FROM bar_rank_score WHERE season_id=?",Integer.class,next));
        assertEquals(next,seasons.seasonAt(SHOP,day.atTime(13,0)).getId());
        assertEquals(1,settle(game(day,13),null));
        Long old=season;assertThrows(RuntimeException.class,()->scores.adjustScore(SHOP,USER,old,5,"late old correction"));
    }
}
