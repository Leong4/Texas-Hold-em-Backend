package co.yixiang.yshop.module.bar.service.job;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.dal.mysql.BarDayCloseMapper;
import co.yixiang.yshop.module.bar.service.BarAssetService;
import co.yixiang.yshop.module.bar.service.BarBattlesService;
import co.yixiang.yshop.module.bar.service.BarRankService;
import co.yixiang.yshop.module.bar.service.BarScoreService;
import co.yixiang.yshop.module.bar.service.BarSeasonService;
import co.yixiang.yshop.module.bar.service.BarShopService;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.Resource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 缺席日结调度测试：断档补账顺序、封账回执幂等。
 */
@Import({BarScoreService.class, BarSeasonService.class, BarAssetService.class, BarShopService.class,
        BarBattlesService.class, BarRankService.class, BarDailyCloseJob.class, ObjectMapper.class})
@TestPropertySource(properties = {
        "spring.datasource.url=${bar.audit.jdbc-url:jdbc:h2:mem:barclose;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.sql.init.schema-locations=${bar.audit.schema:classpath:/sql/bar_full_test.sql}",
        "spring.datasource.username=${bar.audit.jdbc-user:sa}", "spring.sql.init.mode=always",
        })
@Sql(scripts = "/sql/bar_full_clean.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarDailyCloseJobTest extends BaseDbUnitTest {

    @Resource
    private BarDailyCloseJob job;
    @Resource
    private BarSeasonService seasonService;
    @Resource
    private BarScoreService scoreService;
    @Resource
    private BarDayCloseMapper dayCloseMapper;
    @MockitoBean
    private MemberUserApi memberUserApi;
    @Resource
    private javax.sql.DataSource dataSource;
    private org.springframework.jdbc.core.JdbcTemplate jdbc;

    @org.junit.jupiter.api.BeforeEach
    void seedShop() {
        jdbc = new org.springframework.jdbc.core.JdbcTemplate(dataSource);
        jdbc.update("INSERT INTO bar_shop(id,name,status) VALUES(1001,'e2e-shop',0)");
        org.mockito.Mockito.when(memberUserApi.getUser(org.mockito.ArgumentMatchers.anyLong())).thenAnswer(i -> {
            var m = new co.yixiang.yshop.module.member.api.user.dto.MemberUserRespDTO();
            m.setId(i.getArgument(0));
            m.setStatus(0);
            m.setNickname("job-test-member");
            return m;
        });
    }

    @org.junit.jupiter.api.Test
    void backfillClosesEachDayOnceInOrder() {
        // 相对当前营业日计算，避免撞上 12 点切日的时辰
        LocalDate bizToday = co.yixiang.yshop.module.bar.service.engine.BarBusinessDay
                .bizDateOf(LocalDateTime.now(ZoneId.of("Asia/Shanghai")));
        LocalDateTime start = bizToday.minusDays(4).atTime(12, 0);
        Long seasonId = seasonService.createSeason(1001L, "日结调度测试赛季", start, start.plusMonths(3), 0, 0);

        // 已结束的营业日 = bizToday-4 .. bizToday-2（bizToday-1 之前的都结束了）
        int closed1 = job.runOnce(bizToday.minusDays(2));
        assertEquals(3, closed1);
        assertEquals(3, dayCloseMapper.list(1001L, seasonId).size());

        // 未封的最近一个已结束日（bizToday-1）单日补账
        int closed2 = job.runOnce(bizToday.minusDays(1));
        assertEquals(1, closed2);
        assertEquals(4, dayCloseMapper.list(1001L, seasonId).size());

        // 调分落在未封账的当前营业日，再重放历史日期 → 幂等 0
        scoreService.adjustScore(1001L, 90005L, null, 130, "测试调分");
        int replay = job.runOnce(bizToday.minusDays(1));
        assertEquals(0, replay);
        assertEquals(4, dayCloseMapper.list(1001L, seasonId).size());
    }

    @org.junit.jupiter.api.Test
    void backfillsEndedAndCurrentStartedSeasonsWithinTheirBusinessBoundaries() {
        LocalDate bizToday = co.yixiang.yshop.module.bar.service.engine.BarBusinessDay
                .bizDateOf(LocalDateTime.now(ZoneId.of("Asia/Shanghai")));
        LocalDateTime endedStart = bizToday.minusDays(5).atTime(12, 0);
        LocalDateTime endedEnd = bizToday.minusDays(2).atTime(12, 0);
        Long endedSeasonId = seasonService.createSeason(1001L, "已结束日结赛季", endedStart, endedEnd, 0, 0);
        Long currentSeasonId = seasonService.createSeason(1001L, "当前日结赛季", endedEnd,
                bizToday.plusDays(3).atTime(12, 0), 0, 0);

        // 传入当前营业日也只能封到最近已结束营业日（bizToday-1）。
        int closed = job.runOnce(bizToday);

        assertEquals(5, closed);
        assertEquals(List.of(bizToday.minusDays(5), bizToday.minusDays(4), bizToday.minusDays(3)),
                dayCloseMapper.list(1001L, endedSeasonId));
        assertEquals(List.of(bizToday.minusDays(2), bizToday.minusDays(1)),
                dayCloseMapper.list(1001L, currentSeasonId));
    }
}
