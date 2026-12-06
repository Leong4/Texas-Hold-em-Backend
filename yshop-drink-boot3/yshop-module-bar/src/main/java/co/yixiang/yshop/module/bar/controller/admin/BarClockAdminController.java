package co.yixiang.yshop.module.bar.controller.admin;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockDeviceDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockTemplateDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockTemplateLevelDO;
import co.yixiang.yshop.module.bar.service.clock.BarClockDeviceService;
import co.yixiang.yshop.module.bar.service.clock.BarClockSessionService;
import co.yixiang.yshop.module.bar.service.clock.BarClockTemplateService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

@Tag(name = "管理后台 - 盲注时钟")
@RestController
@RequestMapping("/bar/clock")
@Validated
@Slf4j
public class BarClockAdminController {

    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final BarClockTemplateService templateService;
    private final BarClockDeviceService deviceService;
    private final BarClockSessionService sessionService;

    public BarClockAdminController(BarClockTemplateService templateService,
                                   BarClockDeviceService deviceService,
                                   BarClockSessionService sessionService) {
        this.templateService = templateService;
        this.deviceService = deviceService;
        this.sessionService = sessionService;
    }

    // ---------- 模板 ----------

    public record LevelVO(Integer levelNo, Integer smallBlind, Integer bigBlind, Integer ante,
                          Integer durationSec, Boolean isBreak, String note) {}

    @Operation(summary = "模板列表")
    @GetMapping("/template/list")
    @PreAuthorize("@ss.hasPermission('bar:clock:template:query')")
    public CommonResult<List<Map<String, Object>>> templateList(@RequestParam("shopId") Long shopId,
                                                                @RequestParam(value = "status", required = false) Integer status) {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (BarClockTemplateDO t : templateService.list(shopId, status)) {
            rows.add(templateMap(t, templateService.levelsOf(t.getId()).size()));
        }
        return success(rows);
    }

    @Operation(summary = "模板详情（含级别）")
    @GetMapping("/template/get")
    @PreAuthorize("@ss.hasPermission('bar:clock:template:query')")
    public CommonResult<Map<String, Object>> templateGet(@RequestParam("shopId") Long shopId,
                                                         @RequestParam("id") Long id) {
        BarClockTemplateDO t = templateService.get(shopId, id);
        List<BarClockTemplateLevelDO> ls = templateService.levelsOf(id);
        Map<String, Object> row = templateMap(t, ls.size());
        row.put("levels", ls.stream().map(l -> Map.<String, Object>of(
                "levelNo", l.getLevelNo(), "smallBlind", l.getSmallBlind(), "bigBlind", l.getBigBlind(),
                "ante", l.getAnte(), "durationSec", l.getDurationSec(),
                "isBreak", l.getIsBreak() != null && l.getIsBreak() == 1,
                "note", l.getNote() == null ? "" : l.getNote())).toList());
        return success(row);
    }

    @Operation(summary = "新建模板")
    @PostMapping("/template/create")
    @PreAuthorize("@ss.hasPermission('bar:clock:template:create')")
    public CommonResult<Long> templateCreate(@Valid @RequestBody TemplateReqVO req) {
        BarClockTemplateDO t = templateService.create(req.shopId, req.code, req.name,
                !Boolean.FALSE.equals(req.autoAdvance), toLevels(req.levels), req.remark);
        return success(t.getId());
    }

    @Operation(summary = "更新模板（版本+1；进行中场次走快照不受影响）")
    @PutMapping("/template/update")
    @PreAuthorize("@ss.hasPermission('bar:clock:template:update')")
    public CommonResult<Boolean> templateUpdate(@Valid @RequestBody TemplateUpdateReqVO req) {
        templateService.update(req.shopId, req.id, req.name, !Boolean.FALSE.equals(req.autoAdvance),
                toLevels(req.levels), req.remark);
        return success(true);
    }

    @Operation(summary = "模板启停")
    @PutMapping("/template/status")
    @PreAuthorize("@ss.hasPermission('bar:clock:template:update')")
    public CommonResult<Boolean> templateStatus(@Valid @RequestBody TemplateStatusReqVO req) {
        templateService.updateStatus(req.shopId, req.id, req.status);
        return success(true);
    }

    @Operation(summary = "删除模板（被进行中场次引用则拒删）")
    @DeleteMapping("/template/delete")
    @PreAuthorize("@ss.hasPermission('bar:clock:template:delete')")
    public CommonResult<Boolean> templateDelete(@RequestParam("shopId") Long shopId, @RequestParam("id") Long id) {
        templateService.delete(shopId, id);
        return success(true);
    }

    // ---------- 设备 ----------

    @Operation(summary = "生成配对码（一次性，10 分钟）")
    @PostMapping("/device/pair-code")
    @PreAuthorize("@ss.hasPermission('bar:clock:device:create')")
    public CommonResult<BarClockDeviceService.PairCodeCreated> devicePairCode(@Valid @RequestBody PairCodeReqVO req) {
        return success(deviceService.createPairCode(req.shopId, req.tableId, req.deviceName));
    }

    @Operation(summary = "设备列表（含台号/在线/当前场次；不含 token）")
    @GetMapping("/device/list")
    @PreAuthorize("@ss.hasPermission('bar:clock:device:query')")
    public CommonResult<List<Map<String, Object>>> deviceList(@RequestParam("shopId") Long shopId) {
        Map<Long, BarClockSessionDO> byDevice = sessionService.activeSessions(shopId).stream()
                .collect(Collectors.toMap(BarClockSessionDO::getDeviceId, Function.identity(), (a, b) -> a));
        LocalDateTime now = LocalDateTime.now(ZoneId.of("Asia/Shanghai"));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (BarClockDeviceDO d : deviceService.list(shopId)) {
            Map<String, Object> row = new HashMap<>();
            row.put("id", d.getId());
            row.put("deviceNo", d.getDeviceNo());
            row.put("name", d.getName());
            row.put("tableId", d.getTableId());
            row.put("tableCode", d.getTableCode());
            row.put("tableName", d.getTableName());
            row.put("status", d.getStatus());
            row.put("appVersion", d.getAppVersion());
            boolean online = d.getLastSeenAt() != null
                    && d.getLastSeenAt().isAfter(now.minusSeconds(60));
            row.put("online", online && Integer.valueOf(1).equals(d.getStatus()));
            row.put("lastSeenAt", d.getLastSeenAt() == null ? null : d.getLastSeenAt().format(LOG_TIME));
            BarClockSessionDO s = byDevice.get(d.getId());
            if (s != null) {
                row.put("currentSession", Map.of("sessionId", s.getId(), "status", s.getStatus(),
                        "templateCode", s.getTemplateCode(), "elapsedSec", s.getElapsedSec()));
            }
            rows.add(row);
        }
        return success(rows);
    }

    @Operation(summary = "设备启停")
    @PutMapping("/device/status")
    @PreAuthorize("@ss.hasPermission('bar:clock:device:update')")
    public CommonResult<Boolean> deviceStatus(@Valid @RequestBody DeviceStatusReqVO req) {
        deviceService.updateStatus(req.shopId, req.id, req.status);
        return success(true);
    }

    @Operation(summary = "解绑设备（立即失效 token）")
    @DeleteMapping("/device/delete")
    @PreAuthorize("@ss.hasPermission('bar:clock:device:delete')")
    public CommonResult<Boolean> deviceDelete(@RequestParam("shopId") Long shopId, @RequestParam("id") Long id) {
        deviceService.unbind(shopId, id);
        return success(true);
    }

    // ---------- 场次 ----------

    @Operation(summary = "当前场次列表（按台号升序）")
    @GetMapping("/session/live/list")
    @PreAuthorize("@ss.hasPermission('bar:clock:session:query')")
    public CommonResult<List<BarClockSessionService.LiveItem>> sessionLiveList(@RequestParam("shopId") Long shopId) {
        return success(sessionService.liveList(shopId));
    }

    @Operation(summary = "应急停止（电视端下次上报收到 STOP）")
    @PostMapping("/session/stop")
    @PreAuthorize("@ss.hasPermission('bar:clock:session:update')")
    public CommonResult<Boolean> sessionStop(@Valid @RequestBody SessionStopReqVO req) {
        sessionService.stopByAdmin(req.shopId, req.sessionId);
        return success(true);
    }

    // ---------- 请求体 ----------

    @Data
    public static class TemplateReqVO {
        @NotNull(message = "门店不能为空")
        private Long shopId;
        @NotEmpty(message = "模板编码不能为空")
        private String code;
        @NotEmpty(message = "模板名称不能为空")
        private String name;
        private Boolean autoAdvance;
        @NotEmpty(message = "级别不能为空")
        private List<LevelVO> levels;
        private String remark;
    }

    @Data
    public static class TemplateUpdateReqVO {
        @NotNull(message = "门店不能为空")
        private Long shopId;
        @NotNull(message = "模板ID不能为空")
        private Long id;
        @NotEmpty(message = "模板名称不能为空")
        private String name;
        private Boolean autoAdvance;
        @NotEmpty(message = "级别不能为空")
        private List<LevelVO> levels;
        private String remark;
    }

    @Data
    public static class TemplateStatusReqVO {
        @NotNull(message = "门店不能为空")
        private Long shopId;
        @NotNull(message = "模板ID不能为空")
        private Long id;
        @NotNull(message = "状态不能为空")
        private Integer status;
    }

    @Data
    public static class PairCodeReqVO {
        @NotNull(message = "门店不能为空")
        private Long shopId;
        @NotNull(message = "台号不能为空")
        private Long tableId;
        private String deviceName;
    }

    @Data
    public static class DeviceStatusReqVO {
        @NotNull(message = "门店不能为空")
        private Long shopId;
        @NotNull(message = "设备ID不能为空")
        private Long id;
        @NotNull(message = "状态不能为空")
        private Integer status;
    }

    @Data
    public static class SessionStopReqVO {
        @NotNull(message = "门店不能为空")
        private Long shopId;
        @NotNull(message = "场次ID不能为空")
        private Long sessionId;
    }

    // ---------- 内部 ----------

    private List<BarClockTemplateService.LevelInput> toLevels(List<LevelVO> in) {
        if (in == null) return List.of();
        return in.stream().map(v -> new BarClockTemplateService.LevelInput(
                v.levelNo() == null ? 0 : v.levelNo(),
                v.smallBlind() == null ? 0 : v.smallBlind(),
                v.bigBlind() == null ? 0 : v.bigBlind(),
                v.ante() == null ? 0 : v.ante(),
                v.durationSec() == null ? 0 : v.durationSec(),
                Boolean.TRUE.equals(v.isBreak()), v.note())).toList();
    }

    private Map<String, Object> templateMap(BarClockTemplateDO t, int levelCount) {
        Map<String, Object> row = new HashMap<>();
        row.put("id", t.getId());
        row.put("code", t.getCode());
        row.put("name", t.getName());
        row.put("autoAdvance", t.getAutoAdvance() != null && t.getAutoAdvance() == 1);
        row.put("status", t.getStatus());
        row.put("version", t.getVersion());
        row.put("levelCount", levelCount);
        row.put("remark", t.getRemark());
        row.put("updateTime", t.getUpdateTime() == null ? null : t.getUpdateTime().format(LOG_TIME));
        return row;
    }
}
