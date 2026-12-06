package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 桌台
 */
@TableName("bar_table")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarTableDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    private String tableCode;
    private String name;
    /** 0 空闲 1 使用中 */
    private Integer status;
}
