package co.yixiang.yshop.module.bar.service.clock;

import co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil;
import co.yixiang.yshop.framework.common.util.json.JsonUtils;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockDeviceDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockTemplateDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockTemplateLevelDO;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockDeviceMapper;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockSessionMapper;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockTemplateLevelMapper;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockTemplateMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Objects;

import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

/** 时钟场次：open 幂等（同设备一条 1/2）→ report（限流 2s、seq 单调）→ close；STOP 以「场次已被后台结束」下发。 */
@Service
public class BarClockSessionService {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");
    private static final String REPORT_RL_KEY = "clock:rl:";
    private static final Duration REPORT_RL = Duration.ofSeconds(2);

    private final BarClockSessionMapper sessions;
    private final BarClockTemplateMapper templates;
    private final BarClockTemplateLevelMapper levels;
    private final BarClockDeviceMapper devices;
    private final StringRedisTemplate redis;
    private final TransactionTemplate txTemplate;

    public BarClockSessionService(BarClockSessionMapper sessions, BarClockTemplateMapper templates,
                                  BarClockTemplateLevelMapper levels, BarClockDeviceMapper devices,
                                  StringRedisTemplate redis, PlatformTransactionManager transactionManager) {
        this.sessions = sessions;
        this.templates = templates;
        this.levels = levels;
        this.devices = devices;
        this.redis = redis;
        this.txTemplate = new TransactionTemplate(transactionManager);
    }

    /** 模板快照结构（开赛瞬间固化）；POJO 保证 Jackson 往返。 */
    public static class SnapshotLevel {
        public int levelNo; public int smallBlind; public int bigBlind; public int ante;
        public int durationSec; public boolean isBreak; public String note;
        public SnapshotLevel() {}
        public SnapshotLevel(int levelNo, int smallBlind, int bigBlind, int ante, int durationSec, boolean isBreak, String note) {
            this.levelNo = levelNo; this.smallBlind = smallBlind; this.bigBlind = bigBlind;
            this.ante = ante; this.durationSec = durationSec; this.isBreak = isBreak; this.note = note;
        }
    }
    public static class Snapshot {
        public String code; public String name; public int version; public boolean autoAdvance;
        public List<SnapshotLevel> levels;
        public Snapshot() {}
        public Snapshot(String code, String name, int version, boolean autoAdvance, List<SnapshotLevel> levels) {
            this.code = code; this.name = name; this.version = version; this.autoAdvance = autoAdvance; this.levels = levels;
        }
    }

    // ---------- 设备端 ----------

    /** open：同设备已有 1/2 场次则幂等返回既有场次；模板取「启用」态，快照进库。 */
    public BarClockSessionDO open(BarClockDeviceDO device, String templateCode, Integer clientTemplateVersion) {
        BarClockSessionDO active = sessions.lockActiveByDevice(device.getId());
        if (active != null) return active; // 幂等：重复 open 不新建
        if (templateCode == null || templateCode.isBlank()) throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_NOT_FOUND);
        BarClockTemplateDO t = templates.selectOne(new LambdaQueryWrapper<BarClockTemplateDO>()
                .eq(BarClockTemplateDO::getShopId, device.getShopId())
                .eq(BarClockTemplateDO::getCode, templateCode.trim()));
        if (t == null || t.getStatus() == null || t.getStatus() != 1) {
            throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_NOT_FOUND); // 停用/草稿模板不给开赛
        }
        List<BarClockTemplateLevelDO> ls = levels.selectList(new LambdaQueryWrapper<BarClockTemplateLevelDO>()
                .eq(BarClockTemplateLevelDO::getTemplateId, t.getId())
                .orderByAsc(BarClockTemplateLevelDO::getLevelNo));
        if (ls.isEmpty()) throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_INVALID);
        Snapshot snapshot = new Snapshot(t.getCode(), t.getName(), t.getVersion(),
                t.getAutoAdvance() != null && t.getAutoAdvance() == 1,
                ls.stream().map(l -> new SnapshotLevel(l.getLevelNo(), l.getSmallBlind(), l.getBigBlind(),
                        l.getAnte(), l.getDurationSec(), l.getIsBreak() != null && l.getIsBreak() == 1, l.getNote())).toList());

        BarClockSessionDO s = new BarClockSessionDO();
        s.setShopId(device.getShopId());
        s.setDeviceId(device.getId());
        s.setTableId(device.getTableId());
        s.setTableCode(device.getTableCode());
        s.setTableName(device.getTableName());
        s.setTemplateId(t.getId());
        s.setTemplateCode(t.getCode());
        s.setTemplateVersion(t.getVersion());
        s.setTemplateSnapshot(JsonUtils.toJsonString(snapshot));
        s.setStatus(1);
        s.setLevelIndex(0);
        s.setLevelRemainingSec(ls.get(0).getDurationSec());
        s.setElapsedSec(0);
        s.setStartedAt(LocalDateTime.now(ZONE));
        s.setLevelStartedAt(s.getStartedAt());
        s.setLastReportAt(s.getStartedAt());
        s.setSeq(0L);
        sessions.insert(s);
        return s;
    }

    /** report 应答：command=STOP 表示后台已结束该场（TV 收到即本地结束+close(REMOTE)）。 */
    public record ReportResult(String serverTime, String command, Integer configVersion, Long sessionId) {}

    /** report：单设备 2s 限流（超限返回上次快照不报错）；seq 落后忽略；场次已被后台结束 → STOP。 */
    public ReportResult report(BarClockDeviceDO device, Long sessionId, Long seq, String status,
                               Integer levelIndex, Integer levelRemainingSec, Integer elapsedSec) {
        // 限流：SETNX EX 2，命中 → 返回会话当前快照（客户端按同值处理）
        String rlKey = REPORT_RL_KEY + device.getId();
        Boolean first = redis.opsForValue().setIfAbsent(rlKey, "1", REPORT_RL);
        if (!Boolean.TRUE.equals(first)) {
            BarClockSessionDO s = sessions.selectById(sessionId);
            if (s == null || !s.getDeviceId().equals(device.getId())) {
                throw ServiceExceptionUtil.exception(CLOCK_SESSION_NOT_FOUND);
            }
            if (s.getStatus() != null && s.getStatus() == 3) {
                return new ReportResult(nowIso(), "STOP", null, s.getId());
            }
            return new ReportResult(nowIso(), null, null, s.getId());
        }
        return txTemplate.execute(tx -> {
            BarClockSessionDO s = sessions.selectById(sessionId);
            if (s == null || !s.getDeviceId().equals(device.getId())) {
                throw ServiceExceptionUtil.exception(CLOCK_SESSION_NOT_FOUND);
            }
            if (s.getStatus() != null && s.getStatus() == 3) {
                return new ReportResult(nowIso(), "STOP", null, s.getId()); // 后台已结束：让 TV 知晓
            }
            long newSeq = seq == null ? 0 : seq;
            if (newSeq <= (s.getSeq() == null ? 0 : s.getSeq())) {
                // 乱序/重放：不回滚限流键，静默接受但只回快照
                return new ReportResult(nowIso(), null, null, s.getId());
            }
            s.setSeq(newSeq);
            s.setStatus("PAUSED".equalsIgnoreCase(status) ? 2 : 1);
            if (levelIndex != null && levelIndex >= 0) s.setLevelIndex(levelIndex);
            if (levelRemainingSec != null && levelRemainingSec >= 0) s.setLevelRemainingSec(levelRemainingSec);
            if (elapsedSec != null && elapsedSec >= 0) s.setElapsedSec(elapsedSec);
            s.setLastReportAt(LocalDateTime.now(ZONE));
            sessions.updateById(s);
            touchDeviceQuietly(device.getId());
            return new ReportResult(nowIso(), null, null, s.getId());
        });
    }

    /** close：USER 正常结束 / REMOTE 响应后台停止；已结束则幂等。 */
    public void close(BarClockDeviceDO device, Long sessionId, Integer elapsedSec, String reason) {
        txTemplate.executeWithoutResult(tx -> {
            BarClockSessionDO s = sessions.selectById(sessionId);
            if (s == null || !s.getDeviceId().equals(device.getId())) {
                throw ServiceExceptionUtil.exception(CLOCK_SESSION_NOT_FOUND);
            }
            if (s.getStatus() != null && s.getStatus() == 3) return; // 幂等
            s.setStatus(3);
            if (elapsedSec != null && elapsedSec >= 0) s.setElapsedSec(elapsedSec);
            s.setEndedAt(LocalDateTime.now(ZONE));
            sessions.updateById(s);
        });
    }

    /** 后台应急停止：置结束；设备下次 report 收到 STOP。 */
    public void stopByAdmin(Long shopId, Long sessionId) {
        txTemplate.executeWithoutResult(tx -> {
            BarClockSessionDO s = sessions.selectById(sessionId);
            if (s == null || !s.getShopId().equals(shopId)) throw ServiceExceptionUtil.exception(CLOCK_SESSION_NOT_FOUND);
            if (s.getStatus() != null && s.getStatus() == 3) return;
            s.setStatus(3);
            s.setEndedAt(LocalDateTime.now(ZONE));
            sessions.updateById(s);
        });
    }

    // ---------- 查询（工作台 + 小程序同源口径） ----------

    /** 直播条目（从快照解级别；status 1/2 为进行中，3=刚结束仅在 30 分钟窗口内供单台查询）。 */
    public record LiveItem(Long sessionId, Long tableId, String tableCode, String tableName,
                           String templateCode, String templateName, Integer templateVersion,
                           Integer status, Integer levelIndex, Integer levelTotal,
                           Integer smallBlind, Integer bigBlind, Integer ante, boolean isBreak,
                           Integer levelRemainingSec, Integer elapsedSec, Integer minuteNo,
                           boolean autoAdvance, String startedAt, String updatedAt) {}

    public List<LiveItem> liveList(Long shopId) {
        List<BarClockSessionDO> rows = sessions.selectList(new LambdaQueryWrapper<BarClockSessionDO>()
                .eq(BarClockSessionDO::getShopId, shopId)
                .in(BarClockSessionDO::getStatus, 1, 2)
                .orderByAsc(BarClockSessionDO::getTableCode));
        return rows.stream().map(this::toLiveItem).toList();
    }

    /** 单台查询：进行中优先；刚结束（30 分钟内）也返回。 */
    public LiveItem liveOne(Long shopId, Long tableId) {
        BarClockSessionDO active = sessions.selectOne(new LambdaQueryWrapper<BarClockSessionDO>()
                .eq(BarClockSessionDO::getShopId, shopId)
                .eq(BarClockSessionDO::getTableId, tableId)
                .in(BarClockSessionDO::getStatus, 1, 2)
                .orderByDesc(BarClockSessionDO::getId)
                .last("LIMIT 1"));
        if (active != null) return toLiveItem(active);
        LocalDateTime window = LocalDateTime.now(ZONE).minusMinutes(30);
        BarClockSessionDO recent = sessions.selectOne(new LambdaQueryWrapper<BarClockSessionDO>()
                .eq(BarClockSessionDO::getShopId, shopId)
                .eq(BarClockSessionDO::getTableId, tableId)
                .eq(BarClockSessionDO::getStatus, 3)
                .gt(BarClockSessionDO::getEndedAt, window)
                .orderByDesc(BarClockSessionDO::getId)
                .last("LIMIT 1"));
        return recent == null ? null : toLiveItem(recent);
    }

    /** 工作台「当前场次监控」：含设备在线信息（lastReportAt 计算）。 */
    public List<BarClockSessionDO> activeSessions(Long shopId) {
        return sessions.selectList(new LambdaQueryWrapper<BarClockSessionDO>()
                .eq(BarClockSessionDO::getShopId, shopId)
                .in(BarClockSessionDO::getStatus, 1, 2)
                .orderByAsc(BarClockSessionDO::getTableCode));
    }

    public BarClockSessionDO requireShopSession(Long shopId, Long sessionId) {
        BarClockSessionDO s = sessions.selectById(sessionId);
        if (s == null || !s.getShopId().equals(shopId)) throw ServiceExceptionUtil.exception(CLOCK_SESSION_NOT_FOUND);
        return s;
    }

    private void touchDeviceQuietly(Long deviceId) {
        try {
            BarClockDeviceDO d = devices.selectById(deviceId);
            if (d != null) {
                d.setLastSeenAt(LocalDateTime.now());
                devices.updateById(d);
            }
        } catch (RuntimeException ignored) {
            // 上报主流程不受设备触点影响
        }
    }

    private LiveItem toLiveItem(BarClockSessionDO s) {
        Snapshot snapshot = null;
        try {
            snapshot = JsonUtils.parseObject(s.getTemplateSnapshot(), Snapshot.class);
        } catch (RuntimeException ignored) {
            // 快照损坏按空模板降级，列表仍可见场次壳
        }
        List<SnapshotLevel> ls = snapshot == null || snapshot.levels == null ? List.of() : snapshot.levels;
        int idx = s.getLevelIndex() == null ? 0 : Math.min(s.getLevelIndex(), Math.max(ls.size() - 1, 0));
        SnapshotLevel cur = ls.isEmpty() ? null : ls.get(idx);
        int elapsed = s.getElapsedSec() == null ? 0 : s.getElapsedSec();
        return new LiveItem(s.getId(), s.getTableId(), s.getTableCode(), s.getTableName(),
                s.getTemplateCode(), snapshot == null ? null : snapshot.name, s.getTemplateVersion(),
                s.getStatus(), idx, ls.size(),
                cur == null ? null : cur.smallBlind, cur == null ? null : cur.bigBlind,
                cur == null ? null : cur.ante, cur != null && cur.isBreak,
                s.getLevelRemainingSec(), elapsed, elapsed / 60 + 1,
                snapshot != null && snapshot.autoAdvance,
                iso(s.getStartedAt()), iso(s.getLastReportAt()));
    }

    private static String iso(LocalDateTime t) {
        return t == null ? null : t.atZone(ZONE).toOffsetDateTime().toString();
    }

    private static String nowIso() {
        return OffsetDateTime.now(ZONE).toString();
    }

    @SuppressWarnings("unused")
    private static boolean same(Object a, Object b) { return Objects.equals(a, b); }
}
