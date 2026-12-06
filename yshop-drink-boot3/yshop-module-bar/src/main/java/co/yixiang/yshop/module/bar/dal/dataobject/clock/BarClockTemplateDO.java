package co.yixiang.yshop.module.bar.dal.dataobject.clock;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.TableLogic;
import lombok.Data;

import java.time.LocalDateTime;

/** 盲注模板（升盲时钟云同步）。 */
@Data
@TableName("bar_clock_template")
public class BarClockTemplateDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long shopId;
    private String code;
    private String name;
    /** 1=自动升盲 */
    private Integer autoAdvance;
    /** 0草稿 1启用 2停用 */
    private Integer status;
    /** 编辑即 +1；开赛瞬间快照进 session */
    private Integer version;
    private String remark;
    private String creator;
    private LocalDateTime createTime;
    private String updater;
    private LocalDateTime updateTime;
    @TableLogic
    private Boolean deleted;
}
