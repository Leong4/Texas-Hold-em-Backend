package co.yixiang.yshop.module.bar.controller.app;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockDeviceDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockTemplateDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockTemplateLevelDO;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockTemplateLevelMapper;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockTemplateMapper;
import co.yixiang.yshop.module.bar.service.clock.BarClockDeviceService;
import co.yixiang.yshop.module.bar.service.clock.BarClockSessionService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

/** 电视设备端：不走会员登录，凭 X-Clock-Token（sha256 落库）；台号由服务端下发，TV 不上传。 */
@Tag(name = "电视端 - 盲注时钟")
@RestController
@RequestMapping("/bar/clock")
@Validated
public class BarClockDeviceController {

    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    /** 设备鉴权：失效/越权 → HTTP 401（TV 依赖状态码转未配对并停止上报）。 */
    private BarClockDeviceDO requireDeviceOr401(String token, jakarta.servlet.http.HttpServletResponse http) {
        try {
            return deviceService.requireBoundDevice(token);
        } catch (co.yixiang.yshop.framework.common.exception.ServiceException e) {
            if (String.valueOf(co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.CLOCK_TOKEN_INVALID.getCode()).equals(String.valueOf(e.getCode()))) {
                http.setStatus(401);
            }
            throw e;
        }
    }

    private final BarClockDeviceService deviceService;
    private final BarClockSessionService sessionService;
    private final BarClockTemplateMapper templateMapper;
    private final BarClockTemplateLevelMapper templateLevelMapper;

    public BarClockDeviceController(BarClockDeviceService deviceService, BarClockSessionService sessionService,
                                    BarClockTemplateMapper templateMapper, BarClockTemplateLevelMapper templateLevelMapper) {
        this.deviceService = deviceService;
        this.sessionService = sessionService;
        this.templateMapper = templateMapper;
        this.templateLevelMapper = templateLevelMapper;
    }

    @Operation(summary = "配对（凭 6 位一次性码）")
    @PostMapping("/device/pair")
    @PermitAll
    public CommonResult<Map<String, Object>> pair(@Valid @RequestBody PairReq req, HttpServletRequest http) {
        BarClockDeviceService.PairResult r = deviceService.pair(req.getCode(), req.getDeviceNo(),
                req.getName(), req.getAppVersion(), clientIp(http));
        Map<String, Object> data = new HashMap<>();
        data.put("token", r.token());
        data.put("shopId", r.shopId());
        data.put("shopName", r.shopName());
        data.put("tableId", r.tableId());
        data.put("tableCode", r.tableCode());
        data.put("tableName", r.tableName());
        data.put("serverTime", OffsetDateTime.now(ZONE).toString());
        return success(data);
    }

    @Operation(summary = "拉取配置（启用模板集 + 本机当前场次）")
    @GetMapping("/config")
    @PermitAll
    public CommonResult<Map<String, Object>> config(@RequestHeader(value = "X-Clock-Token", required = false) String token,
                                                    HttpServletRequest http, jakarta.servlet.http.HttpServletResponse httpResponse) {
        BarClockDeviceDO device = requireDeviceOr401(token, httpResponse);
        deviceService.touch(device, clientIp(http));
        Map<String, Object> data = new HashMap<>();
        data.put("serverTime", OffsetDateTime.now(ZONE).toString());
        data.put("configVersion", String.valueOf(System.currentTimeMillis() / 1000)); // 模板变更即变
        Map<String, Object> dev = new HashMap<>();
        dev.put("deviceNo", device.getDeviceNo());
        dev.put("tableId", device.getTableId());
        dev.put("tableCode", device.getTableCode());
        dev.put("tableName", device.getTableName());
        data.put("device", dev);
        data.put("templates", enabledTemplates(device.getShopId()));
        BarClockSessionService.LiveItem mine = sessionService.liveOne(device.getShopId(), device.getTableId());
        data.put("session", (mine == null || Integer.valueOf(3).equals(mine.status())) ? null : mine);
        return success(data);
    }

    @Operation(summary = "开赛（同设备幂等）")
    @PostMapping("/session/open")
    @PermitAll
    public CommonResult<Map<String, Object>> open(@RequestHeader(value = "X-Clock-Token", required = false) String token,
                                                  @Valid @RequestBody OpenReq req, jakarta.servlet.http.HttpServletResponse http) {
        BarClockDeviceDO device = requireDeviceOr401(token, http);
        BarClockSessionDO s = sessionService.open(device, req.getTemplateCode(), req.getTemplateVersion());
        Map<String, Object> data = new HashMap<>();
        data.put("sessionId", s.getId());
        data.put("serverTime", OffsetDateTime.now(ZONE).toString());
        data.put("tableCode", s.getTableCode());
        data.put("tableName", s.getTableName());
        return success(data);
    }

    @Operation(summary = "心跳上报（≤1 次/2s，超限返回上次结果）")
    @PostMapping("/session/report")
    @PermitAll
    public CommonResult<BarClockSessionService.ReportResult> report(
            @RequestHeader(value = "X-Clock-Token", required = false) String token,
            @Valid @RequestBody ReportReq req, jakarta.servlet.http.HttpServletResponse http) {
        BarClockDeviceDO device = requireDeviceOr401(token, http);
        return success(sessionService.report(device, req.getSessionId(), req.getSeq(), req.getStatus(),
                req.getLevelIndex(), req.getLevelRemainingSec(), req.getElapsedSec()));
    }

    @Operation(summary = "结束本场")
    @PostMapping("/session/close")
    @PermitAll
    public CommonResult<Boolean> close(@RequestHeader(value = "X-Clock-Token", required = false) String token,
                                       @Valid @RequestBody CloseReq req, jakarta.servlet.http.HttpServletResponse http) {
        BarClockDeviceDO device = requireDeviceOr401(token, http);
        sessionService.close(device, req.getSessionId(), req.getElapsedSec(), req.getReason());
        return success(true);
    }

    /** 启用中的模板（含级别；电视端只读，不可编辑云端模板）。 */
    private List<Map<String, Object>> enabledTemplates(Long shopId) {
        List<BarClockTemplateDO> ts = templateMapper.selectList(new LambdaQueryWrapper<BarClockTemplateDO>()
                .eq(BarClockTemplateDO::getShopId, shopId)
                .eq(BarClockTemplateDO::getStatus, 1)
                .orderByDesc(BarClockTemplateDO::getUpdateTime));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (BarClockTemplateDO t : ts) {
            List<BarClockTemplateLevelDO> ls = templateLevelMapper.selectList(
                    new LambdaQueryWrapper<BarClockTemplateLevelDO>()
                            .eq(BarClockTemplateLevelDO::getTemplateId, t.getId())
                            .orderByAsc(BarClockTemplateLevelDO::getLevelNo));
            List<Map<String, Object>> levels = new ArrayList<>();
            for (BarClockTemplateLevelDO l : ls) {
                Map<String, Object> lm = new HashMap<>();
                lm.put("levelNo", l.getLevelNo());
                lm.put("smallBlind", l.getSmallBlind());
                lm.put("bigBlind", l.getBigBlind());
                lm.put("ante", l.getAnte());
                lm.put("durationSec", l.getDurationSec());
                lm.put("isBreak", l.getIsBreak() != null && l.getIsBreak() == 1);
                lm.put("note", l.getNote());
                levels.add(lm);
            }
            Map<String, Object> tm = new HashMap<>();
            tm.put("code", t.getCode());
            tm.put("name", t.getName());
            tm.put("version", t.getVersion());
            tm.put("autoAdvance", t.getAutoAdvance() != null && t.getAutoAdvance() == 1);
            tm.put("levels", levels);
            rows.add(tm);
        }
        return rows;
    }

    private static String clientIp(HttpServletRequest http) {
        String xff = http.getHeader("X-Forwarded-For");
        return xff == null || xff.isBlank() ? http.getRemoteAddr() : xff.split(",")[0].trim();
    }

    // ---------- 请求体 ----------

    @Data
    public static class PairReq {
        @NotBlank(message = "配对码不能为空")
        private String code;
        private String deviceNo;
        private String name;
        private String appVersion;
    }

    @Data
    public static class OpenReq {
        @NotBlank(message = "模板编码不能为空")
        private String templateCode;
        private Integer templateVersion;
        private String clientStartedAt;
    }

    @Data
    public static class ReportReq {
        @NotNull(message = "场次不能为空")
        private Long sessionId;
        private Long seq;
        @NotBlank(message = "状态不能为空")
        private String status;
        private Integer levelIndex;
        private Integer levelRemainingSec;
        private Integer elapsedSec;
    }

    @Data
    public static class CloseReq {
        @NotNull(message = "场次不能为空")
        private Long sessionId;
        private Integer elapsedSec;
        private String reason;
    }
}
