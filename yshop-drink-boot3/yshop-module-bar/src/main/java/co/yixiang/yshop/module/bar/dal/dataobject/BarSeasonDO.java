package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 段位赛季
 */
@TableName("bar_season")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarSeasonDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    private String name;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    /** 新赛季继承上赛季分比例（%） */
    private Integer inheritRatio;
    /** 继承分上限，0=不限制 */
    private Integer inheritCap;
    /** 0 进行中 1 已结束 */
    private Integer status;
}
