package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 座位（桌+座位号唯一；工作台支持 seat_no 1-9，DEALER 不入座）
 */
@TableName("bar_seat")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarSeatDO extends BaseDO {

    /** Maximum guest seat number supported by the Bar table manager. */
    public static final int MAX_SEAT_NO = 9;

    @TableId
    private Long id;
    private Long shopId;
    private Long tableId;
    private Integer seatNo;
    private Long userId;
    /** 0 空座 1 占用 */
    private Integer status;
    private LocalDateTime seatTime;
}
