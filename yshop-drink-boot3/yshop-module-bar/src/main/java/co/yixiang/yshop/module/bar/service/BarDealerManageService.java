package co.yixiang.yshop.module.bar.service;

import co.yixiang.yshop.module.bar.dal.dataobject.BarDealerDutyDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarRewardRuleDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarScoreRuleDO;
import co.yixiang.yshop.module.bar.dal.dataobject.BarStaffBindingDO;
import co.yixiang.yshop.module.bar.dal.mysql.BarDealerDutyMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarRewardRuleMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarScoreRuleMapper;
import co.yixiang.yshop.module.bar.dal.mysql.BarStaffBindingMapper;
import co.yixiang.yshop.module.bar.enums.BarAssetType;
import co.yixiang.yshop.module.bar.service.engine.BarBusinessDay;
import co.yixiang.yshop.module.system.api.user.AdminUserApi;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import static co.yixiang.yshop.framework.common.exception.util.ServiceExceptionUtil.exception;
import static co.yixiang.yshop.module.bar.enums.ErrorCodeConstants.*;

/**
 * 工作人员 B2b 管理端域：员工绑定（bar_staff_binding）与赛制/奖励（bar_score_rule/bar_reward_rule）。
 * 决策#4/#5：赛制与名次积分由店主在工作台维护，奖励按 赛制×名次×资产 配置；
 * 决策#2 录入路径：会员↔员工账号绑定落库，实时生效（校验不缓存）。
 * 权限（bar:staffbind:write / bar:format:write）由控制器层校验，本服务只做业务校验。
 */
@Service
@RequiredArgsConstructor
public class BarDealerManageService {

    public static final String ROLE_DEALER = "DEALER";
    public static final String ROLE_STAFF = "STAFF";
    private static final Set<String> ROLE_TYPES = Set.of(ROLE_DEALER, ROLE_STAFF);

    private final BarShopService shops;
    private final BarStaffBindingMapper bindings;
    private final BarDealerDutyMapper duties;
    private final BarScoreRuleMapper rules;
    private final BarRewardRuleMapper rewardRules;
    private final BarAssetService assets;
    private final AdminUserApi admins;

    // ---------------- VO ----------------

    /** 赛制列表条目：score_rule 全列 + 该赛制的 reward_rule 列表 */
    public record FormatVO(BarScoreRuleDO rule, List<BarRewardRuleDO> rewards) {}

    // ---------------- 员工绑定 ----------------

    @Transactional(readOnly = true)
    public List<BarStaffBindingDO> bindingList(Long shopId) {
        shops.requireShop(shopId);
        return bindings.selectList(new LambdaQueryWrapper<BarStaffBindingDO>()
                .eq(BarStaffBindingDO::getShopId, shopId)
                .orderByAsc(BarStaffBindingDO::getId));
    }

    /**
     * 录入/换绑（唯一键 shop+user+roleType）：已存在则更新员工账号与状态；
     * 命中逻辑删行走 restore 复位。校验：门店有效、会员有效、角色枚举、
     * admin 员工账号存在且启用（存在性校验，决策#2 录入路径）。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Long bindingUpsert(Long shopId, Long userId, Long adminUserId, String roleType, Integer status) {
        if (shopId == null || shopId <= 0 || userId == null || userId <= 0
                || adminUserId == null || adminUserId <= 0 || roleType == null
                || (status != null && status != 0 && status != 1)) throw exception(INVALID_ARGUMENT);
        if (!ROLE_TYPES.contains(roleType)) throw exception(DEALER_BINDING_INVALID);
        shops.lockShop(shopId);
        shops.requireShop(shopId);
        shops.requireMember(userId);
        var admin = admins.getUser(adminUserId);
        if (admin == null || admin.getStatus() == null || admin.getStatus() != 0) {
            throw exception(DEALER_BINDING_INVALID);
        }
        int effectiveStatus = status == null ? 0 : status;
        BarStaffBindingDO existing = bindings.includingDeleted(shopId, userId, roleType);
        if (ROLE_DEALER.equals(roleType) && (existing == null || Boolean.TRUE.equals(existing.getDeleted())
                || !Objects.equals(existing.getAdminUserId(), adminUserId)
                || !Objects.equals(existing.getStatus(), effectiveStatus))) {
            releaseActiveDuties(shopId, userId);
        }
        if (existing != null) {
            if (Boolean.TRUE.equals(existing.getDeleted())) {
                bindings.restore(existing.getId(), adminUserId, effectiveStatus);
            } else {
                existing.setAdminUserId(adminUserId);
                existing.setStatus(effectiveStatus);
                bindings.updateById(existing);
            }
            return existing.getId();
        }
        BarStaffBindingDO row = new BarStaffBindingDO();
        row.setShopId(shopId);
        row.setUserId(userId);
        row.setAdminUserId(adminUserId);
        row.setRoleType(roleType);
        row.setStatus(effectiveStatus);
        try {
            bindings.insert(row);
        } catch (DuplicateKeyException e) {
            // 并发下唯一键兜底：拒绝即语义冲突，不做二次覆盖
            throw exception(DEALER_BINDING_INVALID);
        }
        return row.getId();
    }

    /** 逻辑删（实时失效；软删行由 includingDeleted 兜底可复位重建）。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void bindingDelete(Long id, Long shopId) {
        if (id == null || id <= 0 || shopId == null || shopId <= 0) throw exception(INVALID_ARGUMENT);
        shops.lockShop(shopId);
        BarStaffBindingDO row = bindings.selectById(id);
        if (row == null || !Objects.equals(row.getShopId(), shopId)) throw exception(INVALID_ARGUMENT);
        if (ROLE_DEALER.equals(row.getRoleType())) releaseActiveDuties(shopId, row.getUserId());
        bindings.deleteById(id);
    }

    // ---------------- 赛制（决策#4/#5 工作台数据源） ----------------

    /** 赛制全列（含停用）+ 每赛制的奖励规则列表（含停用，供工作台管理视图）。 */
    @Transactional(readOnly = true)
    public List<FormatVO> formatList(Long shopId) {
        shops.requireShop(shopId);
        List<BarScoreRuleDO> ruleRows = rules.selectList(new LambdaQueryWrapper<BarScoreRuleDO>()
                .eq(BarScoreRuleDO::getShopId, shopId)
                .orderByAsc(BarScoreRuleDO::getSeasonId, BarScoreRuleDO::getId));
        if (ruleRows.isEmpty()) return List.of();
        Map<String, List<BarRewardRuleDO>> rewardsByFormat = rewardRules.selectList(
                        new LambdaQueryWrapper<BarRewardRuleDO>()
                                .eq(BarRewardRuleDO::getShopId, shopId)
                                .orderByAsc(BarRewardRuleDO::getRank, BarRewardRuleDO::getId))
                .stream().collect(Collectors.groupingBy(BarRewardRuleDO::getFormatCode));
        List<FormatVO> result = new ArrayList<>();
        for (BarScoreRuleDO rule : ruleRows) {
            result.add(new FormatVO(rule, rewardsByFormat.getOrDefault(rule.getFormatCode(), List.of())));
        }
        return result;
    }

    /**
     * 赛制 upsert（唯一键 shop+season+formatCode）：名次积分 1/2/3（first/second/third_point）
     * 与上桌/Rebuy/首胜分一并维护；无赛季传 0 或不传 = 门店默认。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Long formatUpsert(Long shopId, Long seasonId, String formatCode, String formatName,
                             Integer seatPoint, Integer rebuyPoint, Integer firstPoint,
                             Integer secondPoint, Integer thirdPoint, Integer firstWinPoint) {
        if (shopId == null || shopId <= 0 || seasonId != null && seasonId < 0
                || formatCode == null || formatCode.isBlank() || formatCode.length() > 50
                || formatName == null || formatName.isBlank() || formatName.length() > 50
                || anyPointInvalid(seatPoint, rebuyPoint, firstPoint, secondPoint, thirdPoint, firstWinPoint)) {
            throw exception(INVALID_ARGUMENT);
        }
        shops.lockShop(shopId);
        shops.requireShop(shopId);
        long effectiveSeason = seasonId == null ? 0L : seasonId;
        BarScoreRuleDO rule = rules.selectOne(new LambdaQueryWrapper<BarScoreRuleDO>()
                .eq(BarScoreRuleDO::getShopId, shopId)
                .eq(BarScoreRuleDO::getSeasonId, effectiveSeason)
                .eq(BarScoreRuleDO::getFormatCode, formatCode));
        boolean create = rule == null;
        if (create) {
            rule = new BarScoreRuleDO();
            rule.setShopId(shopId);
            rule.setSeasonId(effectiveSeason);
            rule.setFormatCode(formatCode);
        }
        rule.setFormatName(formatName);
        rule.setSeatPoint(nvl(seatPoint));
        rule.setRebuyPoint(nvl(rebuyPoint));
        rule.setFirstPoint(nvl(firstPoint));
        rule.setSecondPoint(nvl(secondPoint));
        rule.setThirdPoint(nvl(thirdPoint));
        rule.setFirstWinPoint(nvl(firstWinPoint));
        rule.setStatus(0);
        if (create) {
            rules.insert(rule);
        } else {
            rules.updateById(rule);
        }
        return rule.getId();
    }

    // ---------------- 奖励规则 ----------------

    /**
     * 奖励规则 upsert（唯一键 shop+season+format+rank+assetType+itemId）：
     * TICKET 必须带券种（assets.validateGrant 校验券种有效与数量>0），其余券种固定 0。
     */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public Long rewardUpsert(Long shopId, Long seasonId, String formatCode, Integer rank,
                             String assetType, Long itemId, Long amount, Integer status) {
        if (shopId == null || shopId <= 0 || seasonId != null && seasonId < 0
                || formatCode == null || formatCode.isBlank() || formatCode.length() > 50
                || rank == null || rank < 1 || rank > 3
                || (status != null && status != 0 && status != 1)) throw exception(INVALID_ARGUMENT);
        BarAssetType type = parseAssetType(assetType);
        shops.lockShop(shopId);
        shops.requireShop(shopId);
        long effectiveSeason = seasonId == null ? 0L : seasonId;
        long effectiveItem = itemId == null ? 0L : itemId;
        long effectiveAmount = amount == null ? 0L : amount;
        if (effectiveAmount <= 0) throw exception(DEALER_REWARD_RULE_INVALID);
        // 复用记账口径校验：类型/券种形态（TICKET 必带券种）+ 券种存在 + 数量为正
        assets.validateGrant(shopId, type, effectiveItem, effectiveAmount);
        int effectiveStatus = status == null ? 0 : status;
        BarRewardRuleDO existing = rewardRules.includingDeleted(shopId, effectiveSeason,
                formatCode, rank, type.name(), effectiveItem);
        if (existing != null) {
            if (Boolean.TRUE.equals(existing.getDeleted())) {
                rewardRules.restore(existing.getId(), effectiveAmount, effectiveStatus);
            } else {
                existing.setAssetAmount(effectiveAmount);
                existing.setStatus(effectiveStatus);
                rewardRules.updateById(existing);
            }
            return existing.getId();
        }
        BarRewardRuleDO row = new BarRewardRuleDO();
        row.setShopId(shopId);
        row.setSeasonId(effectiveSeason);
        row.setFormatCode(formatCode);
        row.setRank(rank);
        row.setAssetType(type.name());
        row.setAssetItemId(effectiveItem);
        row.setAssetAmount(effectiveAmount);
        row.setStatus(effectiveStatus);
        try {
            rewardRules.insert(row);
        } catch (DuplicateKeyException e) {
            throw exception(DEALER_REWARD_RULE_INVALID);
        }
        return row.getId();
    }

    /** 逻辑删奖励规则。 */
    @Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
    public void rewardDelete(Long id, Long shopId) {
        if (id == null || id <= 0 || shopId == null || shopId <= 0) throw exception(INVALID_ARGUMENT);
        shops.lockShop(shopId);
        BarRewardRuleDO row = rewardRules.selectById(id);
        if (row == null || !Objects.equals(row.getShopId(), shopId)) throw exception(INVALID_ARGUMENT);
        rewardRules.deleteById(id);
    }

    // ---------------- 内部 ----------------

    private void releaseActiveDuties(Long shopId, Long userId) {
        duties.update(null, new LambdaUpdateWrapper<BarDealerDutyDO>()
                .eq(BarDealerDutyDO::getShopId, shopId)
                .eq(BarDealerDutyDO::getUserId, userId)
                .eq(BarDealerDutyDO::getStatus, 0)
                .set(BarDealerDutyDO::getStatus, 1)
                .set(BarDealerDutyDO::getReleaseTime, BarBusinessDay.now().withNano(0)));
    }

    private BarAssetType parseAssetType(String value) {
        if (value == null || value.isBlank()) throw exception(ASSET_TYPE_INVALID);
        try {
            return BarAssetType.valueOf(value);
        } catch (IllegalArgumentException e) {
            throw exception(ASSET_TYPE_INVALID);
        }
    }

    private boolean anyPointInvalid(Integer... points) {
        for (Integer point : points) {
            if (point != null && (point < 0 || point > 10000)) return true;
        }
        return false;
    }

    private int nvl(Integer value) {
        return value == null ? 0 : value;
    }
}
