package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 工作人员在岗记录（同桌同时仅一名在岗由应用层校验）
 */
@TableName("bar_dealer_duty")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarDealerDutyDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    /** 桌号（bar_table.id） */
    private Long tableId;
    /** 在岗工作人员会员编号 */
    private Long userId;
    /** 在岗工作人员员工账号编号（操作留痕链） */
    private Long adminUserId;
    /** 0 在岗 1 离岗 */
    private Integer status;
    /** 上岗（扫码确认）时间 */
    private LocalDateTime claimTime;
    /** 离岗时间 */
    private LocalDateTime releaseTime;
}
