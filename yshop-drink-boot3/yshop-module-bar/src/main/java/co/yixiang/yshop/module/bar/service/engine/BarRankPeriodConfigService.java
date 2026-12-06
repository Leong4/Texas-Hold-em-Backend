package co.yixiang.yshop.module.bar.service.engine;

import co.yixiang.yshop.module.bar.dal.mysql.BarConfigMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Service;

import jakarta.annotation.Resource;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.atomic.AtomicReference;

/**
 * #022/#023 v3 排行榜周期体系 · **统一配置服务**（全系统只此一处读写）。
 *
 * 可配项（infra_config 键值，缺省值见各常量）：
 * - bar.business-day.cutoff-hour   营业日切分点（0-23，默认 10：次日 10:00 前归前一营业日）
 * - bar.rank.week-start-day        周起始日（0=周日…6=周六，默认 0=周日，内测 #012 口径）
 * - bar.rank.year-enabled          年榜开关（true/false，默认 true）
 *
 * 语义：规则变更**只影响新周期**——历史周期由 biz_date 落库值重新聚合，归属日不变；本服务负责
 * 配置热刷新（60s）、写入（insert-or-update infra_config）与**操作记录**（bar_rank_period_config_log）。
 */
@Service
@Slf4j
public class BarRankPeriodConfigService implements SmartInitializingSingleton {

    public static final String WEEK_START_DAY_KEY = "bar.rank.week-start-day";
    public static final String YEAR_ENABLED_KEY = "bar.rank.year-enabled";
    public static final int DEFAULT_WEEK_START_DAY = 0; // 0=周日
    public static final boolean DEFAULT_YEAR_ENABLED = true;

    static final Duration REFRESH_INTERVAL = Duration.ofSeconds(60);
    private static final DateTimeFormatter SNAPSHOT_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss").withZone(ZoneId.of("Asia/Shanghai"));

    private final BarConfigMapper configMapper;
    private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

    /** 周起始日（0=周日…6=周六）。 */
    private volatile int weekStartDay = DEFAULT_WEEK_START_DAY;
    /** 年榜开关。 */
    private volatile boolean yearEnabled = DEFAULT_YEAR_ENABLED;
    /** 最近一次加载成功时间（判空用）。 */
    private final AtomicReference<LocalDateTime> lastLoadedAt = new AtomicReference<>(null);

    public BarRankPeriodConfigService(@org.springframework.beans.factory.annotation.Autowired BarConfigMapper configMapper) {
        this.configMapper = configMapper;
    }

    @Override
    public void afterSingletonsInstantiated() {
        refresh();
        scheduler.setThreadNamePrefix("bar-rank-config-");
        scheduler.initialize();
        scheduler.scheduleAtFixedRate(this::refresh, REFRESH_INTERVAL);
    }

    void refresh() {
        try {
            Integer weekStart = readInt(WEEK_START_DAY_KEY);
            if (weekStart != null && weekStart >= 0 && weekStart <= 6) {
                this.weekStartDay = weekStart;
            } else if (weekStart != null) {
                log.warn("[barRankPeriodConfig][周起始日配置非法（0-6），保持原值：{}]", weekStart);
            }
            Boolean yearEnabled = readBool(YEAR_ENABLED_KEY);
            if (yearEnabled != null) {
                this.yearEnabled = yearEnabled;
            }
            Integer cutoff = readInt(BarBusinessDay.CUTOFF_HOUR_KEY);
            if (cutoff != null) {
                BarBusinessDay.setCutoffHour(cutoff);
            }
            lastLoadedAt.set(LocalDateTime.now(ZoneId.of("Asia/Shanghai")));
        } catch (Exception readFailure) {
            // 读取失败保持上次生效值，避免影响营业归属。
            log.warn("[barRankPeriodConfig][周期配置读取失败，保持原值：{}]", readFailure.getMessage());
        }
    }

    private Integer readInt(String key) {
        String value = configMapper.selectValue(key);
        if (value == null || value.isBlank()) return null;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException badValue) {
            log.warn("[barRankPeriodConfig][配置非法（期望整数），key={} value={}]", key, value);
            return null;
        }
    }

    private Boolean readBool(String key) {
        String value = configMapper.selectValue(key);
        if (value == null || value.isBlank()) return null;
        if ("true".equalsIgnoreCase(value.trim())) return Boolean.TRUE;
        if ("false".equalsIgnoreCase(value.trim())) return Boolean.FALSE;
        log.warn("[barRankPeriodConfig][配置非法（期望 true/false），key={} value={}]", key, value);
        return null;
    }

    // ---------------- 读取（统一入口：解析器与接口都从这里取配置） ----------------

    /** 周起始日（0=周日…6=周六）。 */
    public int weekStartDay() { return weekStartDay; }

    /** 年榜是否启用。 */
    public boolean yearEnabled() { return yearEnabled; }

    /** 营业日切分点（小时）。 */
    public int cutoffHour() { return BarBusinessDay.cutoffHour(); }

    /** 北京时间当前营业日。 */
    public LocalDate currentBizDate() {
        return BarBusinessDay.bizDateOf(BarBusinessDay.now(), BarBusinessDay.cutoffHour());
    }

    // ---------------- 写入（insert-or-update + 操作记录） ----------------

    /** 操作记录载体：每次保存写入一条快照，满足「变更需留操作记录」。 */
    public record PeriodConfigSnapshot(int cutoffHour, int weekStartDay, boolean yearEnabled, String savedAt) {
    }

    public PeriodConfigSnapshot currentSnapshot() {
        return new PeriodConfigSnapshot(cutoffHour(), weekStartDay, yearEnabled,
                SNAPSHOT_TIME.format(LocalDateTime.now(ZoneId.of("Asia/Shanghai"))));
    }

    /**
     * 保存周期规则配置（仅接受合法值；全部非法时不动配置也不写记录）。
     * 语义：只影响新周期——biz_date 落库后归属不变，历史榜单数值不变。
     *
     * @param cutoffHour    营业日切分点 0-23；null=不修改
     * @param weekStartDay  周起始日 0-6；null=不修改
     * @param yearEnabled   年榜开关；null=不修改
     * @param operator      操作人（管理端账号，用于操作记录）
     */
    public PeriodConfigSnapshot save(Integer cutoffHour, Integer weekStartDay, Boolean yearEnabled, String operator) {
        boolean anyValid = false;
        if (cutoffHour != null && cutoffHour >= 0 && cutoffHour <= 23) {
            writeKey(BarBusinessDay.CUTOFF_HOUR_KEY, String.valueOf(cutoffHour), operator);
            BarBusinessDay.setCutoffHour(cutoffHour);
            anyValid = true;
        }
        if (weekStartDay != null && weekStartDay >= 0 && weekStartDay <= 6) {
            writeKey(WEEK_START_DAY_KEY, String.valueOf(weekStartDay), operator);
            this.weekStartDay = weekStartDay;
            anyValid = true;
        }
        if (yearEnabled != null) {
            writeKey(YEAR_ENABLED_KEY, String.valueOf(yearEnabled), operator);
            this.yearEnabled = yearEnabled;
            anyValid = true;
        }
        PeriodConfigSnapshot snapshot = currentSnapshot();
        if (anyValid) {
            recordChange(snapshot, operator);
        }
        return snapshot;
    }

    private void writeKey(String key, String value, String operator) {
        if (configMapper.updateValue(key, value) == 0) {
            configMapper.insertValue(key, value);
        }
        // 操作记录把 updater 归属记录进日志表；infra_config 的 updater 仍为通用 '1'。
        log.info("[barRankPeriodConfig][配置已保存 key={} value={} operator={}]", key, value, operator);
    }

    private void recordChange(PeriodConfigSnapshot snapshot, String operator) {
        try {
            configMapper.insertPeriodConfigLog(
                    "cutoff=" + snapshot.cutoffHour() + ";weekStartDay=" + snapshot.weekStartDay()
                            + ";yearEnabled=" + snapshot.yearEnabled() + ";savedAt=" + snapshot.savedAt(),
                    operator == null || operator.isBlank() ? "admin" : operator);
        } catch (Exception logFailure) {
            // 操作记录失败不阻断配置保存，但必须留痕到日志。
            log.error("[barRankPeriodConfig][操作记录写入失败 snapshot={} operator={}]", snapshot, operator, logFailure);
        }
    }
}
