package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil;
import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.INVALID_ARGUMENT;
import co.yixiang.yshop.module.bar.dal.dataobject.BarNoticeDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarNoticeMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;


/**
 * 店内活动公告：工作台 CRUD + 小程序上架列表（2026-11-10）。
 * 写入走 bar:notice:write 权限与门店范围校验；读取（小程序）PermitAll 只回上架内容。
 */
@Service
public class BarNoticeService {

    public static final String NOTICE_WRITE_PERMISSION = "bar:notice:write";
    public static final int STATUS_ON = 0;
    public static final int STATUS_OFF = 1;

    private final BarNoticeMapper notices;
    private final BarAccess access;

    public BarNoticeService(BarNoticeMapper notices, BarAccess access) {
        this.notices = notices;
        this.access = access;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Long create(Long shopId, String title, String kicker, String img, Integer sortNo, Integer status) {
        validate(shopId, title, img);
        BarNoticeDO notice = new BarNoticeDO();
        notice.setShopId(shopId);
        notice.setTitle(title.trim());
        notice.setKicker(kicker == null || kicker.isBlank() ? "POSTER" : kicker.trim());
        notice.setImg(img.trim());
        notice.setSortNo(sortNo == null ? 0 : sortNo);
        notice.setStatus(status == null ? STATUS_ON : status);
        notices.insert(notice);
        return notice.getId();
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void update(Long shopId, Long id, String title, String kicker, String img, Integer sortNo, Integer status) {
        BarNoticeDO existing = requireShopNotice(shopId, id);
        validate(shopId, title, img);
        existing.setTitle(title.trim());
        existing.setKicker(kicker == null || kicker.isBlank() ? "POSTER" : kicker.trim());
        if (img != null && !img.isBlank()) existing.setImg(img.trim());
        existing.setSortNo(sortNo == null ? existing.getSortNo() : sortNo);
        existing.setStatus(status == null ? existing.getStatus() : status);
        notices.updateById(existing);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void delete(Long shopId, Long id) {
        BarNoticeDO existing = requireShopNotice(shopId, id);
        notices.deleteById(existing.getId());
    }

    /** 小程序公告栏：仅上架，排序大者在前。 */
    public List<BarNoticeDO> listOnShelf(Long shopId) {
        if (shopId == null || shopId <= 0) throw exception(INVALID_ARGUMENT);
        return notices.selectList(new LambdaQueryWrapper<BarNoticeDO>()
                .eq(BarNoticeDO::getShopId, shopId)
                .eq(BarNoticeDO::getStatus, STATUS_ON)
                .orderByDesc(BarNoticeDO::getSortNo)
                .orderByDesc(BarNoticeDO::getId));
    }

    /** 工作台管理列表：全部状态。 */
    public List<BarNoticeDO> listForAdmin(Long shopId) {
        if (shopId == null || shopId <= 0) throw exception(INVALID_ARGUMENT);
        return notices.selectList(new LambdaQueryWrapper<BarNoticeDO>()
                .eq(BarNoticeDO::getShopId, shopId)
                .orderByDesc(BarNoticeDO::getSortNo)
                .orderByDesc(BarNoticeDO::getId));
    }

    private BarNoticeDO requireShopNotice(Long shopId, Long id) {
        if (shopId == null || shopId <= 0 || id == null || id <= 0) throw exception(INVALID_ARGUMENT);
        BarNoticeDO notice = notices.selectById(id);
        if (notice == null || !shopId.equals(notice.getShopId())) throw exception(INVALID_ARGUMENT);
        return notice;
    }

    private void validate(Long shopId, String title, String img) {
        if (shopId == null || shopId <= 0 || title == null || title.isBlank() || title.length() > 60
                || img == null || img.isBlank() || img.length() > 500) throw exception(INVALID_ARGUMENT);
        // 写入权限与门店范围：与工作台其他写入口同一门禁口径。
        access.require(NOTICE_WRITE_PERMISSION, shopId);
    }
}
