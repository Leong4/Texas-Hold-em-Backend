package co.yixiang.yshop.module.bar.service.clock;

import co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil;
import co.yixiang.yshop.framework.common.util.json.JsonUtils;
import co.yixiang.yshop.module.bar.dal.dataobject.BarTableDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockDeviceDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarTableMapper;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockDeviceMapper;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockSessionMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

/** 电视设备：配对码（Redis 一次性）→ 绑定下发 token（仅存 sha256）；同台号绑定即踢旧设备。 */
@Service
public class BarClockDeviceService {

    private static final String PAIR_KEY = "clock:pair:";
    private static final Duration PAIR_TTL = Duration.ofSeconds(600);

    private final BarClockDeviceMapper devices;
    private final BarClockSessionMapper sessions;
    private final BarTableMapper tables;
    private final StringRedisTemplate redis;
    private final TransactionTemplate txTemplate;

    private final SecureRandom random = new SecureRandom();

    public BarClockDeviceService(BarClockDeviceMapper devices, BarClockSessionMapper sessions,
                                 BarTableMapper tables,
                                 StringRedisTemplate redis, PlatformTransactionManager transactionManager) {
        this.devices = devices;
        this.sessions = sessions;
        this.tables = tables;
        this.redis = redis;
        this.txTemplate = new TransactionTemplate(transactionManager);
    }

    /** 配对码入参/出参。 */
    public record PairCodeCreated(String code, int expireSeconds, boolean replaceExisting) {}
    /** Jackson 反序列化用 POJO（record 依赖 -parameters，稳妥起见手写）。 */
    public static class PairPayload {
        public Long shopId;
        public Long tableId;
        public String deviceName;
        public PairPayload() {}
        public PairPayload(Long shopId, Long tableId, String deviceName) {
            this.shopId = shopId; this.tableId = tableId; this.deviceName = deviceName;
        }
    }

    /** 工作台生成 6 位配对码：指定台号；该台号已绑设备则返回 replaceExisting=true（前端二次确认后仍调本接口）。 */
    public PairCodeCreated createPairCode(Long shopId, Long tableId, String deviceName) {
        BarTableDO table = tables.selectById(tableId);
        if (table == null || !table.getShopId().equals(shopId)) throw ServiceExceptionUtil.exception(SHOP_NOT_FOUND);
        BarClockDeviceDO bound = devices.selectBoundByTable(shopId, tableId);
        String code = String.format("%06d", random.nextInt(1_000_000));
        PairPayload payload = new PairPayload(shopId, tableId, deviceName);
        // 一次性：TTL 600s；取出即删由 pair() 负责
        redis.opsForValue().set(PAIR_KEY + code, JsonUtils.toJsonString(payload), PAIR_TTL);
        return new PairCodeCreated(code, (int) PAIR_TTL.toSeconds(), bound != null);
    }

    /** 设备端凭码配对：码一次性（取出即删）；同台号旧设备立即失效（status=2 停用 + 清 token）。 */
    public record PairResult(String token, Long shopId, String shopName, Long tableId,
                             String tableCode, String tableName, Long deviceId) {}

    @Transactional(rollbackFor = Exception.class)
    public PairResult pair(String code, String deviceNo, String name, String appVersion, String clientIp) {
        String key = PAIR_KEY + (code == null ? "" : code.trim());
        String json = redis.opsForValue().get(key);
        if (json == null) throw ServiceExceptionUtil.exception(CLOCK_PAIR_CODE_INVALID);
        redis.delete(key); // 一次性
        PairPayload payload = JsonUtils.parseObject(json, PairPayload.class);
        if (payload == null || payload.shopId == null || payload.tableId == null) {
            throw ServiceExceptionUtil.exception(CLOCK_PAIR_CODE_INVALID);
        }
        BarTableDO table = tables.selectById(payload.tableId);
        if (table == null) throw ServiceExceptionUtil.exception(CLOCK_PAIR_CODE_INVALID);

        return txTemplate.execute(status -> {
            // 同台号旧设备：踢下线（解绑可重绑）
            BarClockDeviceDO old = devices.selectBoundByTable(payload.shopId, payload.tableId);
            if (old != null) {
                kickDevice(old.getId());
            }
            String token = newToken();
            BarClockDeviceDO device;
            if (deviceNo != null && !deviceNo.isBlank()) {
                device = devices.selectOne(new LambdaQueryWrapper<BarClockDeviceDO>()
                        .eq(BarClockDeviceDO::getDeviceNo, deviceNo.trim()));
            } else {
                device = null;
            }
            if (device == null) {
                device = new BarClockDeviceDO();
                device.setShopId(payload.shopId);
                device.setDeviceNo(deviceNo == null || deviceNo.isBlank() ? shortNo() : deviceNo.trim());
            }
            device.setName(name == null || name.isBlank() ? payload.deviceName : name);
            device.setTableId(table.getId());
            device.setTableCode(table.getTableCode());
            device.setTableName(table.getName());
            device.setTokenHash(sha256Hex(token));
            device.setStatus(1);
            device.setAppVersion(appVersion);
            device.setLastSeenAt(LocalDateTime.now());
            device.setLastIp(clientIp);
            if (device.getId() == null) devices.insert(device);
            else devices.updateById(device);
            return new PairResult(token, payload.shopId, null, table.getId(), table.getTableCode(), table.getName(), device.getId());
        });
    }

    /** 按 X-Clock-Token 解析设备；失效/停用 → CLOCK_TOKEN_INVALID（TV 收 401 转未配对）。 */
    public BarClockDeviceDO requireBoundDevice(String rawToken) {
        if (rawToken == null || rawToken.isBlank()) throw ServiceExceptionUtil.exception(CLOCK_TOKEN_INVALID);
        BarClockDeviceDO device = devices.selectByTokenHash(sha256Hex(rawToken.trim()));
        if (device == null || device.getStatus() == null || device.getStatus() != 1
                || device.getTokenHash() == null) {
            throw ServiceExceptionUtil.exception(CLOCK_TOKEN_INVALID);
        }
        return device;
    }

    public void touch(BarClockDeviceDO device, String clientIp) {
        device.setLastSeenAt(LocalDateTime.now());
        device.setLastIp(clientIp);
        devices.updateById(device);
    }

    /** 设备列表（含台号/在线/当前场次由调用方组装；不含 token）。 */
    public List<BarClockDeviceDO> list(Long shopId) {
        return devices.selectList(new LambdaQueryWrapper<BarClockDeviceDO>()
                .eq(BarClockDeviceDO::getShopId, shopId)
                .orderByDesc(BarClockDeviceDO::getStatus)
                .orderByDesc(BarClockDeviceDO::getUpdateTime));
    }

    public void updateStatus(Long shopId, Long id, Integer status) {
        BarClockDeviceDO d = requireShopDevice(shopId, id);
        d.setStatus(status);
        devices.updateById(d);
        if (status == null || status != 1) kickDevice(d.getId()); // 停用/解绑立即失效 token
    }

    /** 解绑：立即失效 token，允许重新配对。 */
    public void unbind(Long shopId, Long id) {
        BarClockDeviceDO d = requireShopDevice(shopId, id);
        d.setStatus(2);
        devices.updateById(d);
        kickDevice(d.getId());
    }

    /** 踢下线：显式 UPDATE 置 NULL（updateById 忽略 null 字段，清不掉 token）。 */
    private void kickDevice(Long deviceId) {
        com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<BarClockDeviceDO> kick =
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<BarClockDeviceDO>()
                        .set(BarClockDeviceDO::getStatus, 2)
                        .set(BarClockDeviceDO::getTokenHash, null)
                        .eq(BarClockDeviceDO::getId, deviceId);
        if (devices.update(null, kick) != 1) throw ServiceExceptionUtil.exception(CLOCK_DEVICE_NOT_FOUND);
        // 被踢设备的未结束场次一并结束（无人上报，避免 live 永挂孤儿）
        co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO active =
                sessions.selectOne(new LambdaQueryWrapper<co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO>()
                        .eq(co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO::getDeviceId, deviceId)
                        .in(co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO::getStatus, 1, 2)
                        .orderByDesc(co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO::getId)
                        .last("LIMIT 1"));
        if (active != null) {
            com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO> end =
                    new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO>()
                            .set(co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO::getStatus, 3)
                            .set(co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO::getEndedAt, LocalDateTime.now())
                            .eq(co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO::getId, active.getId())
                            .in(co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO::getStatus, 1, 2);
            sessions.update(null, end);
        }
    }

    private BarClockDeviceDO requireShopDevice(Long shopId, Long id) {
        BarClockDeviceDO d = devices.selectById(id);
        if (d == null || !d.getShopId().equals(shopId)) throw ServiceExceptionUtil.exception(CLOCK_DEVICE_NOT_FOUND);
        return d;
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }

    private String shortNo() {
        String alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        StringBuilder sb = new StringBuilder("TV");
        for (int i = 0; i < 6; i++) sb.append(alphabet.charAt(random.nextInt(alphabet.length())));
        return sb.toString();
    }

    public static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("sha-256 unavailable", e);
        }
    }
}
