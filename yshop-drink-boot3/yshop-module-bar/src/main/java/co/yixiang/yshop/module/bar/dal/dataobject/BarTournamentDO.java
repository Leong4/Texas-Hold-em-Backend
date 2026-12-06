package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 赛事
 */
@TableName("bar_tournament")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarTournamentDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    private Long seasonId;
    private String formatCode;
    private String name;
    /** 开局时间（计分归属依据） */
    private LocalDateTime startTime;
    /** 0 待开赛 1 进行中 2 已结算 3 作废 */
    private Integer status;
    /** 本局所在桌号；null = 历史无桌局/未绑桌（一桌一局约束由应用层校验） */
    private Long tableId;
    /** 开局时在岗工作人员记录（bar_dealer_duty.id）；null = 历史无工作人员链路 */
    private Long dealerDutyId;
    /** 开局时计分规则快照 JSON */
    private String ruleSnapshot;
    /** 结算结果 JSON */
    private String resultJson;

    /** 当前审批状态（API 展示字段，不持久化）。 */
    @TableField(exist = false)
    private String approvalState;
    /** 当前可操作草稿版本（API 展示字段，不持久化）。 */
    @TableField(exist = false)
    private String revision;
}
