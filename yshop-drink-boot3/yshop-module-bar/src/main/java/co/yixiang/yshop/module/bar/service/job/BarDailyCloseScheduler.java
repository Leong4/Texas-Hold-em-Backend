package co.yixiang.yshop.module.bar.service.job;

import co.yixiang.yshop.module.bar.dal.mysql.BarConfigMapper;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ScheduledFuture;

import static co.yixiang.yshop.framework.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;

/**
 * 缺席日结的运行时调度：开关与时间持久化在 infra_config（bar.daily-close.*），
 * 管理端 POST /task/schedule 可实时开关与改 cron（动态重排，无需重启）。默认关闭。
 */
@Slf4j
@Component
public class BarDailyCloseScheduler implements SmartInitializingSingleton {

    static final ZoneId BUSINESS_ZONE = ZoneId.of("Asia/Shanghai");

    public static final String KEY_ENABLED = "bar.daily-close.enabled";
    public static final String KEY_CRON = "bar.daily-close.cron";
    public static final String DEFAULT_CRON = "0 40 12 * * ?";

    private final BarConfigMapper configMapper;
    private final BarDailyCloseJob job;
    private final TransactionTemplate transactionTemplate;
    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
    private ScheduledFuture<?> future;
    private boolean enabled;
    private String cron = DEFAULT_CRON;
    private long generation;

    @Autowired
    public BarDailyCloseScheduler(BarConfigMapper configMapper, BarDailyCloseJob job,
                                  PlatformTransactionManager transactionManager) {
        this(configMapper, job, new TransactionTemplate(transactionManager));
    }

    BarDailyCloseScheduler(BarConfigMapper configMapper, BarDailyCloseJob job,
                           TransactionTemplate transactionTemplate) {
        this.configMapper = configMapper;
        this.job = job;
        this.transactionTemplate = transactionTemplate;
    }

    @Override
    public void afterSingletonsInstantiated() {
        scheduler.setThreadNamePrefix("bar-close-");
        scheduler.initialize();
        String persistedCron = configMapper.selectValue(KEY_CRON);
        boolean persistedEnabled = "true".equalsIgnoreCase(configMapper.selectValue(KEY_ENABLED));
        apply(persistedEnabled,
                persistedCron == null || persistedCron.isBlank() ? DEFAULT_CRON : persistedCron);
        log.info("[barDailyCloseScheduler][启动应用：enabled={} cron={}]", enabled, cron);
    }

    /** 当前调度状态（管理端查询） */
    public synchronized Map<String, Object> current() {
        Map<String, Object> vo = new LinkedHashMap<>();
        vo.put("enabled", enabled);
        vo.put("cron", cron);
        if (enabled && future != null && !future.isCancelled()) {
            LocalDateTime next = CronExpression.parse(cron).next(LocalDateTime.now(BUSINESS_ZONE));
            vo.put("nextFireTime", next);
        }
        return vo;
    }

    /** 应用新的开关/时间：校验 cron → 重排 → 持久化 */
    public synchronized void apply(boolean newEnabled, String newCron) {
        if (newCron == null || newCron.isBlank() || !CronExpression.isValidExpression(newCron)) {
            throw ServiceExceptionUtil.exception(BAD_REQUEST);
        }
        long nextGeneration = generation + 1;
        ScheduledFuture<?> nextFuture = null;
        if (newEnabled) {
            CronTrigger trigger = new CronTrigger(newCron, BUSINESS_ZONE);
            nextFuture = scheduler.schedule(
                    () -> runIfPublished(nextGeneration), trigger);
        }
        try {
            persist(newEnabled, newCron);
        } catch (RuntimeException | Error e) {
            if (nextFuture != null) {
                nextFuture.cancel(false);
            }
            throw e;
        }
        if (future != null) {
            future.cancel(false);
        }
        future = nextFuture;
        enabled = newEnabled;
        cron = newCron;
        generation = nextGeneration;
        log.info("[barDailyCloseScheduler][应用调度：enabled={} cron={}]", enabled, cron);
    }

    private void runIfPublished(long expectedGeneration) {
        synchronized (this) {
            if (!enabled || generation != expectedGeneration) {
                return;
            }
        }
        job.runOnce(targetDate(LocalDateTime.now(BUSINESS_ZONE)));
    }

    static LocalDate targetDate(LocalDateTime now) {
        return BarBusinessDay.bizDateOf(now).minusDays(1);
    }

    private void persist(boolean en, String cronExpr) {
        transactionTemplate.executeWithoutResult(status -> {
            upsertConfig(KEY_ENABLED, String.valueOf(en));
            upsertConfig(KEY_CRON, cronExpr);
        });
    }

    private void upsertConfig(String key, String value) {
        if (configMapper.updateValue(key, value) == 0) {
            configMapper.insertValue(key, value);
        }
    }

    @jakarta.annotation.PreDestroy
    public void destroy() {
        scheduler.shutdown();
    }
}
