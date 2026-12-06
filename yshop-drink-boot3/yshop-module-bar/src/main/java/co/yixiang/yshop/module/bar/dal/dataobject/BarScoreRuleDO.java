package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 赛制计分规则（shop+season+format 唯一）
 */
@TableName("bar_score_rule")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarScoreRuleDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    /** 赛季编号，0=门店默认规则 */
    private Long seasonId;
    private String formatCode;
    private String formatName;
    private Integer seatPoint;
    private Integer rebuyPoint;
    private Integer firstPoint;
    private Integer secondPoint;
    private Integer thirdPoint;
    private Integer firstWinPoint;
    /** 0 启用 1 停用 */
    private Integer status;
    /** 计分日（内测 #012）：SUN..SAT 或 DATE:yyyy-MM-dd；null=未指定 */
    private String scoreDay;
    /** 计分时间（内测 #012）：HH:mm；null=未指定 */
    private String scoreTime;
}
