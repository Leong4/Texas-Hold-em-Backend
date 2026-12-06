package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 会员段位分（唯一键 shop+user+season）
 */
@TableName("bar_rank_score")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarRankScoreDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    private Long userId;
    private Long seasonId;
    private Integer score;
    /** 已达最高段位名（礼包防重发） */
    private String tierName;
    /** 已达最高段位门槛 */
    private Integer tierThreshold;
    /** Current score was reached at this time; legacy unknown times remain null. */
    private java.time.LocalDateTime scoreReachedTime;
}
