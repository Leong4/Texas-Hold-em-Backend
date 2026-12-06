package co.yixiang.yshop.module.bar.controller.app;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.module.bar.service.clock.BarClockSessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

/** 小程序：进行中赛事只读（会员登录链；不返回 deviceId/token）。 */
@Tag(name = "小程序 - 盲注时钟直播")
@RestController
@RequestMapping("/bar/clock")
@Validated
@Slf4j
public class BarClockLiveController {

    private final BarClockSessionService sessionService;

    public BarClockLiveController(BarClockSessionService sessionService) {
        this.sessionService = sessionService;
    }

    @Operation(summary = "进行中场次列表（按台号升序）")
    @GetMapping("/live/list")
    public CommonResult<Map<String, Object>> liveList(@RequestParam("shopId") Long shopId) {
        List<BarClockSessionService.LiveItem> items = sessionService.liveList(shopId);
        Map<String, Object> data = new HashMap<>();
        data.put("serverTime", OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).toString());
        data.put("items", items);
        return success(data);
    }

    @Operation(summary = "单台场次（含 30 分钟内刚结束）")
    @GetMapping("/live")
    public CommonResult<Map<String, Object>> live(@RequestParam("shopId") Long shopId,
                                                  @RequestParam("tableId") Long tableId) {
        BarClockSessionService.LiveItem item = sessionService.liveOne(shopId, tableId);
        Map<String, Object> data = new HashMap<>();
        data.put("serverTime", OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).toString());
        data.put("item", item);
        return success(data);
    }
}
