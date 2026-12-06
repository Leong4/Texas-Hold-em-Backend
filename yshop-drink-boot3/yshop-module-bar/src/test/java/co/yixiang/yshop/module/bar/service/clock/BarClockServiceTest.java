package co.yixiang.yshop.module.bar.service.clock;

import co.yixiang.yshop.framework.test.core.ut.BaseDbUnitTest;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockDeviceDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockTemplateDO;
import co.yixiang.yshop.module.bar.service.clock.BarClockSessionService.LiveItem;
import co.yixiang.yshop.module.member.api.user.MemberUserApi;
import jakarta.annotation.Resource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static co.yixiang.yshop.framework.test.core.util.AssertUtils.assertServiceException;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 盲注时钟云同步：配对一次性/同台踢旧/token 越权/open 幂等/seq 乱序/快照隔离/live 口径。 */
@Import({BarClockTemplateService.class, BarClockDeviceService.class, BarClockSessionService.class})
@TestPropertySource(properties = {
        "spring.datasource.url=${bar.clock.jdbc-url:jdbc:h2:mem:barclock;MODE=MYSQL;DATABASE_TO_UPPER=false;NON_KEYWORDS=value;}",
        "spring.datasource.username=${bar.clock.jdbc-user:sa}",
        "spring.sql.init.schema-locations=${bar.clock.schema:classpath:/sql/bar_full_test.sql}",
        "spring.sql.init.mode=always"})
@Sql(scripts = "/sql/bar_full_clean.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD)
class BarClockServiceTest extends BaseDbUnitTest {

    private static final Long SHOP = 1001L;
    private static final Long TABLE_1 = 6L;

    @Resource
    private BarClockTemplateService templateService;
    @Resource
    private BarClockDeviceService deviceService;
    @Resource
    private BarClockSessionService sessionService;
    @Resource
    private DataSource dataSource;

    @MockitoBean
    private MemberUserApi members;
    @MockitoBean
    private StringRedisTemplate redis;
    @MockitoBean
    private PlatformTransactionManager transactionManager;

    private ValueOperations<String, String> valueOps;
    /** 模拟 Redis 配对码：code -> payload json（取出即删由测试侧控制）。 */
    private final AtomicReference<String> pairCodeJson = new AtomicReference<>();

    @BeforeEach
    void setup() {
        valueOps = mock(ValueOperations.class);
        lenient().when(redis.opsForValue()).thenReturn(valueOps);
        // 配对码写入：捕获 code
        lenient().doAnswer(inv -> {
            String key = inv.getArgument(0, String.class);
            pairCodeJson.set(key.substring("clock:pair:".length()) + "|" + inv.getArgument(1, String.class));
            return null;
        }).when(valueOps).set(anyString(), anyString(), any(Duration.class));
        // 配对码读取：一次性
        lenient().when(valueOps.get(anyString())).thenAnswer(inv -> {
            String key = inv.getArgument(0, String.class);
            String captured = pairCodeJson.get();
            if (captured == null || !key.equals("clock:pair:" + captured.split("\\|", 2)[0])) return null;
            pairCodeJson.set(null); // 取出即删
            return captured.split("\\|", 2)[1];
        });
        // report 限流：放行
        lenient().when(valueOps.setIfAbsent(anyString(), anyString(), any(Duration.class))).thenReturn(Boolean.TRUE);

        JdbcTemplate jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM bar_table WHERE id=?", TABLE_1);
        jdbc.update("INSERT INTO bar_table (id, shop_id, table_code, name, status) VALUES (?, ?, ?, ?, 0)",
                TABLE_1, SHOP, "T1", "一号桌");
    }

    private Long createTemplate(String code) {
        return templateService.create(SHOP, code, "周末深筹", true, List.of(
                new BarClockTemplateService.LevelInput(1, 100, 200, 0, 900, false, null),
                new BarClockTemplateService.LevelInput(2, 200, 400, 25, 900, false, null),
                new BarClockTemplateService.LevelInput(3, 0, 0, 0, 300, true, "休息")), null).getId();
    }

    private BarClockDeviceService.PairResult pairDevice(String deviceNo, Long tableId) {
        BarClockDeviceService.PairCodeCreated pc = deviceService.createPairCode(SHOP, tableId, "电视");
        return deviceService.pair(pc.code(), deviceNo, "TV-" + deviceNo, "1.0.3", "127.0.0.1");
    }

    private BarClockDeviceDO bindDevice(String deviceNo, Long tableId) {
        return deviceService.requireBoundDevice(pairDevice(deviceNo, tableId).token());
    }

    @Test
    void pairCodeIsOneTimeAndKicksOldDeviceOnSameTable() {
        createTemplate("blind12");
        BarClockDeviceService.PairResult first = pairDevice("TVA1A1A1", TABLE_1);
        assertNotNull(first.token());
        BarClockDeviceDO boundA = deviceService.requireBoundDevice(first.token());
        assertEquals("T1", boundA.getTableCode());
        assertEquals(TABLE_1, boundA.getTableId());

        // 同台号第二台配对：replaceExisting 提示 + 旧设备立即失效
        BarClockDeviceService.PairCodeCreated pc2 = deviceService.createPairCode(SHOP, TABLE_1, "电视");
        assertTrue(pc2.replaceExisting());
        BarClockDeviceService.PairResult second = deviceService.pair(pc2.code(), "TVB2B2B2", "TV-B", "1.0.3", "127.0.0.1");
        // 旧设备 token 立即失效
        assertServiceException(() -> deviceService.requireBoundDevice(first.token()), CLOCK_TOKEN_INVALID);
        // 新设备绑定同台号
        BarClockDeviceDO boundB = deviceService.requireBoundDevice(second.token());
        assertEquals(TABLE_1, boundB.getTableId());
    }

    @Test
    void invalidOrUnknownTokenIsRejected() {
        createTemplate("blind12");
        assertServiceException(() -> deviceService.requireBoundDevice("not-a-token"), CLOCK_TOKEN_INVALID);
        assertServiceException(() -> deviceService.requireBoundDevice(null), CLOCK_TOKEN_INVALID);
    }

    @Test
    void pairCodeCannotBeReplayed() {
        createTemplate("blind12");
        BarClockDeviceService.PairCodeCreated pc = deviceService.createPairCode(SHOP, TABLE_1, "电视");
        deviceService.pair(pc.code(), "TVC3C3C3", "TV-C", "1.0.3", "127.0.0.1");
        assertServiceException(() -> deviceService.pair(pc.code(), "TVD4D4D4", "TV-D", "1.0.3", "127.0.0.1"),
                CLOCK_PAIR_CODE_INVALID);
    }

    @Test
    void openIsIdempotentAndSnapshotsTemplate() {
        Long t = createTemplate("blind12");
        BarClockDeviceDO device = bindDevice("TVE5E5E5", TABLE_1);
        BarClockSessionDO s1 = sessionService.open(device, "blind12", null);
        BarClockSessionDO s2 = sessionService.open(device, "blind12", null);
        assertEquals(s1.getId(), s2.getId()); // 幂等：不新建
        assertEquals(1, s1.getTemplateVersion());

        // 快照隔离：模板热更（version+1、一级改为 500/1000）后进行中场次不变
        templateService.update(SHOP, t, "周末深筹v2", true, List.of(
                new BarClockTemplateService.LevelInput(1, 500, 1000, 0, 600, false, null),
                new BarClockTemplateService.LevelInput(2, 1000, 2000, 50, 600, false, null)), null);
        List<LiveItem> live = sessionService.liveList(SHOP);
        assertEquals(1, live.size());
        LiveItem item = live.get(0);
        assertEquals(Integer.valueOf(1), item.templateVersion()); // 场次仍是旧版本
        assertEquals(Integer.valueOf(100), item.smallBlind());    // 盲注来自快照
        assertEquals(Integer.valueOf(3), item.levelTotal());
    }

    @Test
    void staleSeqReportIsIgnoredWithoutError() {
        createTemplate("blind12");
        BarClockDeviceDO device = bindDevice("TVF6F6F6", TABLE_1);
        BarClockSessionDO s = sessionService.open(device, "blind12", null);

        sessionService.report(device, s.getId(), 5L, "RUNNING", 1, 300, 1500);
        LiveItem after5 = sessionService.liveList(SHOP).get(0);
        assertEquals(Integer.valueOf(26), after5.minuteNo()); // 1500s → 第 26 分钟
        assertEquals(Integer.valueOf(1), after5.levelIndex()); // 上报的 0 基级别号

        // 乱序（seq 3 < 5）：不报错，但状态不回退
        BarClockSessionService.ReportResult r = sessionService.report(device, s.getId(), 3L, "RUNNING", 0, 900, 200);
        assertNotNull(r.serverTime());
        LiveItem afterStale = sessionService.liveList(SHOP).get(0);
        assertEquals(Integer.valueOf(26), afterStale.minuteNo()); // 状态未回退
    }

    @Test
    void closeRemovesFromLiveListAndKeepsRecentForSingleQuery() {
        createTemplate("blind12");
        BarClockDeviceDO device = bindDevice("TVG7G7G7", TABLE_1);
        BarClockSessionDO s = sessionService.open(device, "blind12", null);
        sessionService.report(device, s.getId(), 1L, "RUNNING", 2, 100, 6100);
        assertEquals(1, sessionService.liveList(SHOP).size());

        sessionService.close(device, s.getId(), 6100, "USER");
        assertTrue(sessionService.liveList(SHOP).isEmpty()); // 列表只含进行中
        LiveItem recent = sessionService.liveOne(SHOP, TABLE_1);
        assertNotNull(recent); // 单台查询 30 分钟窗口内可见「刚结束」
        assertEquals(Integer.valueOf(3), recent.status());
    }

    @Test
    void adminStopMakesNextReportReturnStopCommand() {
        createTemplate("blind12");
        BarClockDeviceDO device = bindDevice("TVH8H8H8", TABLE_1);
        BarClockSessionDO s = sessionService.open(device, "blind12", null);
        sessionService.report(device, s.getId(), 1L, "RUNNING", 0, 900, 120);

        sessionService.stopByAdmin(SHOP, s.getId());
        BarClockSessionService.ReportResult r = sessionService.report(device, s.getId(), 2L, "RUNNING", 0, 900, 240);
        assertEquals("STOP", r.command());
    }

    @Test
    void templateValidationRejectsBadConfigs() {
        // 小盲 >= 大盲
        assertServiceException(() -> templateService.create(SHOP, "bad1", "x", true,
                List.of(new BarClockTemplateService.LevelInput(1, 200, 200, 0, 900, false, null)), null),
                CLOCK_TEMPLATE_INVALID);
        // 时长越界
        assertServiceException(() -> templateService.create(SHOP, "bad2", "x", true,
                List.of(new BarClockTemplateService.LevelInput(1, 100, 200, 0, 30, false, null)), null),
                CLOCK_TEMPLATE_INVALID);
        // 超过 60 级
        List<BarClockTemplateService.LevelInput> tooMany = new java.util.ArrayList<>();
        for (int i = 0; i < 61; i++) {
            tooMany.add(new BarClockTemplateService.LevelInput(i + 1, 100, 200, 0, 900, false, null));
        }
        assertServiceException(() -> templateService.create(SHOP, "bad3", "x", true, tooMany, null),
                CLOCK_TEMPLATE_INVALID);
        // 重复编码
        createTemplate("dup");
        assertServiceException(() -> createTemplate("dup"), CLOCK_TEMPLATE_CODE_EXISTS);
    }

    @Test
    void deleteRejectedWhileSessionActive() {
        Long t = createTemplate("blind12");
        BarClockDeviceDO device = bindDevice("TVI9I9I9", TABLE_1);
        sessionService.open(device, "blind12", null);
        assertServiceException(() -> templateService.delete(SHOP, t), CLOCK_TEMPLATE_IN_USE);
        // 结束后可删
        BarClockSessionDO active = sessionService.activeSessions(SHOP).get(0);
        sessionService.stopByAdmin(SHOP, active.getId());
        templateService.delete(SHOP, t);
        assertServiceException(() -> templateService.get(SHOP, t), CLOCK_TEMPLATE_NOT_FOUND);
    }
}
