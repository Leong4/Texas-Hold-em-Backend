package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 酒水券种定义
 */
@TableName("bar_ticket_item")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarTicketItemDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    private String name;
    /** 面额（分） */
    private Integer denomFen;
    /** 0 启用 1 停用 */
    private Integer status;
}
