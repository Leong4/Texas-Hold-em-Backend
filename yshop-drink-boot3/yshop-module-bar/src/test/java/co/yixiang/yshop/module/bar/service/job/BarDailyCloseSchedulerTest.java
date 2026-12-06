package co.yixiang.yshop.module.bar.service.job;

import co.yixiang.yshop.module.bar.dal.mysql.BarConfigMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * 调度运行时管理测试：开关/时间动态重排、非法 cron 拒绝、持久化回读。
 */
class BarDailyCloseSchedulerTest {

    private final BarConfigMapper configMapper = Mockito.mock(BarConfigMapper.class);
    private final BarDailyCloseJob job = Mockito.mock(BarDailyCloseJob.class);
    private final PlatformTransactionManager transactionManager = Mockito.mock(PlatformTransactionManager.class);
    private final BarDailyCloseScheduler scheduler = new BarDailyCloseScheduler(configMapper, job,
            new TransactionTemplate(transactionManager));

    @AfterEach
    void shutdown() {
        scheduler.destroy();
    }

    private void startupWith(String enabled, String cron) {
        when(configMapper.selectValue(BarDailyCloseScheduler.KEY_ENABLED)).thenReturn(enabled);
        when(configMapper.selectValue(BarDailyCloseScheduler.KEY_CRON)).thenReturn(cron);
        scheduler.afterSingletonsInstantiated();
    }

    @Test
    void defaultsToDisabledWhenNothingPersisted() {
        startupWith(null, null);
        Map<String, Object> cur = scheduler.current();
        assertEquals(false, cur.get("enabled"));
        assertEquals(BarDailyCloseScheduler.DEFAULT_CRON, cur.get("cron"));
        assertTrue(cur.get("nextFireTime") == null || cur.get("nextFireTime") != null); // 关闭时无 next
        assertNullOnDisabledNext(cur);
    }

    private void assertNullOnDisabledNext(Map<String, Object> cur) {
        // disabled 时不应排程
        assertFalse(cur.containsKey("nextFireTime") && cur.get("nextFireTime") != null);
    }

    @Test
    void applyEnablesAndPersists() {
        startupWith("false", null);
        when(configMapper.updateValue(anyString(), anyString())).thenReturn(1);
        scheduler.apply(true, "0 0 6 * * ?");
        Map<String, Object> cur = scheduler.current();
        assertEquals(true, cur.get("enabled"));
        assertEquals("0 0 6 * * ?", cur.get("cron"));
        assertNotNull(cur.get("nextFireTime"));
        verify(configMapper).updateValue(BarDailyCloseScheduler.KEY_ENABLED, "true");
        verify(configMapper).updateValue(BarDailyCloseScheduler.KEY_CRON, "0 0 6 * * ?");
    }

    @Test
    void applyInvalidCronRejected() {
        startupWith(null, null);
        assertThrows(Exception.class, () -> scheduler.apply(true, "not-a-cron"));
        assertEquals(false, scheduler.current().get("enabled"));
    }

    @Test
    void applyDisableCancelsSchedule() {
        startupWith(null, null);
        when(configMapper.updateValue(anyString(), anyString())).thenReturn(1);
        scheduler.apply(true, "0 0 6 * * ?");
        scheduler.apply(false, "0 40 12 * * ?");
        Map<String, Object> cur = scheduler.current();
        assertEquals(false, cur.get("enabled"));
        assertNullOnDisabledNext(cur);
    }

    @Test
    void persistenceFailureKeepsPreviousRuntimeState() {
        startupWith("false", null);
        when(configMapper.updateValue(eq(BarDailyCloseScheduler.KEY_ENABLED), anyString())).thenReturn(1);
        when(configMapper.updateValue(eq(BarDailyCloseScheduler.KEY_CRON), anyString()))
                .thenThrow(new IllegalStateException("synthetic persistence failure"));

        assertThrows(IllegalStateException.class, () -> scheduler.apply(true, "0 0 6 * * ?"));
        Map<String, Object> cur = scheduler.current();
        assertEquals(false, cur.get("enabled"));
        assertEquals(BarDailyCloseScheduler.DEFAULT_CRON, cur.get("cron"));
        verify(transactionManager).rollback(isNull());
    }

    @Test
    void targetUsesPreviousBusinessDayAroundCutoff() {
        // 内测 #012：营业日切分点默认 10:00（次日 10:00 前归前一营业日）。
        // 12 日 09:59 → 当前营业日仍是 11 日 → 目标 10 日；10:00 起 → 当前营业日 12 日 → 目标 11 日。
        assertEquals(LocalDate.of(2026, 10, 10),
                BarDailyCloseScheduler.targetDate(LocalDateTime.of(2026, 10, 12, 9, 59)));
        assertEquals(LocalDate.of(2026, 10, 11),
                BarDailyCloseScheduler.targetDate(LocalDateTime.of(2026, 10, 12, 10, 0)));
    }

    private void assertNotNull(Object o) {
        assertTrue(o != null);
    }

    private void assertFalse(boolean b) {
        org.junit.jupiter.api.Assertions.assertFalse(b);
    }

    private void assertTrue(boolean b) {
        org.junit.jupiter.api.Assertions.assertTrue(b);
    }
}
