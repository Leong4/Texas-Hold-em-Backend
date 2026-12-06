package co.yixiang.yshop.module.bar.service.clock;

import co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockTemplateDO;
import co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockTemplateLevelDO;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockSessionMapper;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockTemplateLevelMapper;
import co.yixiang.yshop.module.bar.dal.mysql.clock.BarClockTemplateMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

/** 盲注模板 CRUD（级别整表替换，编辑即 version+1；进行中场次走快照不受影响）。 */
@Service
@RequiredArgsConstructor
public class BarClockTemplateService {

    private final BarClockTemplateMapper templates;
    private final BarClockTemplateLevelMapper levels;
    private final BarClockSessionMapper sessions;

    /** 级别行入参（管理端提交结构）。 */
    public record LevelInput(int levelNo, int smallBlind, int bigBlind, int ante,
                             int durationSec, boolean isBreak, String note) {}

    public List<BarClockTemplateDO> list(Long shopId, Integer status) {
        LambdaQueryWrapper<BarClockTemplateDO> q = new LambdaQueryWrapper<BarClockTemplateDO>()
                .eq(BarClockTemplateDO::getShopId, shopId)
                .orderByDesc(BarClockTemplateDO::getUpdateTime);
        if (status != null) q.eq(BarClockTemplateDO::getStatus, status);
        return templates.selectList(q);
    }

    public BarClockTemplateDO get(Long shopId, Long id) {
        BarClockTemplateDO t = templates.selectById(id);
        if (t == null || !t.getShopId().equals(shopId)) throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_NOT_FOUND);
        return t;
    }

    public List<BarClockTemplateLevelDO> levelsOf(Long templateId) {
        return levels.selectList(new LambdaQueryWrapper<BarClockTemplateLevelDO>()
                .eq(BarClockTemplateLevelDO::getTemplateId, templateId)
                .orderByAsc(BarClockTemplateLevelDO::getLevelNo));
    }

    @Transactional(rollbackFor = Exception.class)
    public BarClockTemplateDO create(Long shopId, String code, String name, boolean autoAdvance,
                                     List<LevelInput> levelsInput, String remark) {
        validateLevels(levelsInput);
        if (templates.selectCount(new LambdaQueryWrapper<BarClockTemplateDO>()
                .eq(BarClockTemplateDO::getShopId, shopId)
                .eq(BarClockTemplateDO::getCode, code)) > 0) {
            throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_CODE_EXISTS);
        }
        BarClockTemplateDO t = new BarClockTemplateDO();
        t.setShopId(shopId);
        t.setCode(code);
        t.setName(name);
        t.setAutoAdvance(autoAdvance ? 1 : 0);
        t.setStatus(1); // 新建即启用（工作台可再停用）
        t.setVersion(1);
        t.setRemark(remark);
        templates.insert(t);
        replaceLevels(t.getId(), levelsInput);
        return t;
    }

    /** 更新：名称/自动升盲/级别整表替换；版本 +1。code 与 shop 不可改。 */
    @Transactional(rollbackFor = Exception.class)
    public BarClockTemplateDO update(Long shopId, Long id, String name, boolean autoAdvance,
                                     List<LevelInput> levelsInput, String remark) {
        BarClockTemplateDO t = get(shopId, id);
        validateLevels(levelsInput);
        t.setName(name);
        t.setAutoAdvance(autoAdvance ? 1 : 0);
        if (remark != null) t.setRemark(remark);
        t.setVersion(t.getVersion() + 1);
        templates.updateById(t);
        levels.delete(new LambdaQueryWrapper<BarClockTemplateLevelDO>()
                .eq(BarClockTemplateLevelDO::getTemplateId, id));
        replaceLevels(id, levelsInput);
        return t;
    }

    public void updateStatus(Long shopId, Long id, Integer status) {
        BarClockTemplateDO t = get(shopId, id);
        if (status == null || status < 0 || status > 2) throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_INVALID);
        t.setStatus(status);
        templates.updateById(t);
    }

    /** 删除：被进行中场次（status 1/2）引用则拒删。 */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long shopId, Long id) {
        BarClockTemplateDO t = get(shopId, id);
        Long active = sessions.selectCount(new LambdaQueryWrapper<co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO>()
                .eq(co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO::getTemplateId, id)
                .in(co.yixiang.yshop.module.bar.dal.dataobject.clock.BarClockSessionDO::getStatus, 1, 2));
        if (active != null && active > 0) throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_IN_USE);
        templates.deleteById(t.getId());
        levels.delete(new LambdaQueryWrapper<BarClockTemplateLevelDO>()
                .eq(BarClockTemplateLevelDO::getTemplateId, id));
    }

    private void replaceLevels(Long templateId, List<LevelInput> inputs) {
        int no = 1;
        for (LevelInput in : inputs) {
            BarClockTemplateLevelDO l = new BarClockTemplateLevelDO();
            l.setTemplateId(templateId);
            l.setLevelNo(no++);
            l.setSmallBlind(in.smallBlind());
            l.setBigBlind(in.bigBlind());
            l.setAnte(in.ante());
            l.setDurationSec(in.durationSec());
            l.setIsBreak(in.isBreak() ? 1 : 0);
            l.setNote(in.note());
            levels.insert(l);
        }
    }

    /** 级别数 1-60；时长 60-3599；非休息级 small<big；休息级两者可为 0 但不能为负； ante≥0。 */
    public static void validateLevels(List<LevelInput> inputs) {
        if (inputs == null || inputs.isEmpty() || inputs.size() > 60) {
            throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_INVALID);
        }
        for (int i = 0; i < inputs.size(); i++) {
            LevelInput in = inputs.get(i);
            if (in.durationSec() < 60 || in.durationSec() > 3599) throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_INVALID);
            if (in.smallBlind() < 0 || in.bigBlind() < 0 || in.ante() < 0) throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_INVALID);
            if (!in.isBreak() && in.smallBlind() <= 0) throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_INVALID);
            if (!in.isBreak() && in.smallBlind() >= in.bigBlind()) throw ServiceExceptionUtil.exception(CLOCK_TEMPLATE_INVALID);
        }
    }
}
