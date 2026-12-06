package co.yixiang.yshop.module.bar.controller.admin;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.module.bar.dal.dataobject.BarNoticeDO;
import co.yixiang.yshop.module.bar.service.BarNoticeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

import static co.yixiang.yshop.framework.common.pojo.CommonResult.success;

/**
 * 店内活动公告管理（工作台）：上传海报走既有 infra 文件上传接口，这里只存 URL。
 */
@Tag(name = "酒馆·店内活动公告")
@RestController
@RequestMapping("/bar/notice")
public class BarNoticeController {

    private final BarNoticeService noticeService;

    public BarNoticeController(BarNoticeService noticeService) {
        this.noticeService = noticeService;
    }

    public record NoticeReqVO(Long shopId, Long id, String title, String kicker, String img,
                              Integer sortNo, Integer status) {}

    @GetMapping("/admin-list")
    @Operation(summary = "本店公告列表（全部状态）")
    public CommonResult<List<Map<String, Object>>> adminList(@RequestParam("shopId") Long shopId) {
        return success(noticeService.listForAdmin(shopId).stream().map(BarNoticeController::toMap).toList());
    }

    @PostMapping("/create")
    @Operation(summary = "新增公告")
    public CommonResult<Long> create(@RequestBody NoticeReqVO req) {
        return success(noticeService.create(req.shopId(), req.title(), req.kicker(), req.img(), req.sortNo(), req.status()));
    }

    @PutMapping("/update")
    @Operation(summary = "修改公告")
    public CommonResult<Boolean> update(@RequestBody NoticeReqVO req) {
        noticeService.update(req.shopId(), req.id(), req.title(), req.kicker(), req.img(), req.sortNo(), req.status());
        return success(true);
    }

    @DeleteMapping("/delete")
    @Operation(summary = "删除公告")
    public CommonResult<Boolean> delete(@RequestParam("shopId") Long shopId, @RequestParam("id") Long id) {
        noticeService.delete(shopId, id);
        return success(true);
    }

    static Map<String, Object> toMap(BarNoticeDO notice) {
        return Map.of(
                "id", notice.getId(),
                "shopId", notice.getShopId(),
                "title", notice.getTitle(),
                "kicker", notice.getKicker() == null ? "" : notice.getKicker(),
                "img", notice.getImg() == null ? "" : notice.getImg(),
                "sortNo", notice.getSortNo() == null ? 0 : notice.getSortNo(),
                "status", notice.getStatus() == null ? 0 : notice.getStatus(),
                "createTime", notice.getCreateTime() == null ? 0L : notice.getCreateTime().toInstant(java.time.ZoneOffset.ofHours(8)).toEpochMilli()
        );
    }
}
