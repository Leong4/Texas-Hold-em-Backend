package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/**
 * 段位分流水
 */
@TableName("bar_score_flow")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarScoreFlowDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    private Long userId;
    private Long seasonId;
    private Integer delta;
    /** Requested points before zero clamping; delta is the applied change. */
    private Integer requestedDelta;
    private Integer afterScore;
    /** SETTLE/TASK/PENALTY/INHERIT/GIFT/ADJUST */
    private String bizType;
    private Long bizId;
    private String reason;
    /** 归属营业日（按赛事开局时间 12 点切日） */
    private LocalDate bizDate;
}
