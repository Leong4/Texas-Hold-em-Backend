package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 按名次奖励规则（同赛制每名次可配多资产 = 多行）
 */
@TableName("bar_reward_rule")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarRewardRuleDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    /** 赛季编号，0 = 门店默认（对齐 bar_score_rule 覆盖习惯） */
    private Long seasonId;
    /** 赛制编码（与 bar_score_rule.formatCode 同域） */
    private String formatCode;
    /** 名次 1/2/3；rank 是 MySQL 8 保留字，生成 SQL 须带反引号（H2 不保留，单测拦不住） */
    @TableField("`rank`")
    private Integer rank;
    /** 奖励资产类型（BarAssetType 枚举值） */
    private String assetType;
    /** 券种编号；TICKET 券种必填，其余固定 0 */
    private Long assetItemId;
    /** 发放数量（见 sql/bar-schema.sql 文件头单位约定） */
    private Long assetAmount;
    /** 0 启用 1 停用 */
    private Integer status;
}
