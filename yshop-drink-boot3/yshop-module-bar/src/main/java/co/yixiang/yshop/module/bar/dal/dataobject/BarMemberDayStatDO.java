package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDate;

/**
 * 会员营业日统计（唯一键 shop+user+biz_date）
 */
@TableName("bar_member_day_stat")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarMemberDayStatDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    private Long userId;
    /** 营业日（12 点切日） */
    private LocalDate bizDate;
    private Integer playedCount;
    private Integer top3Count;
    /** 是否已获每日首胜 */
    private Integer firstWin;
    private String firstWinFormat;
}
