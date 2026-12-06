package co.yixiang.yshop.module.bar.dal.dataobject.clock;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 盲注模板级别；级别数 1-60，small<big（休息级可为 0），duration 60-3599s。 */
@Data
@TableName("bar_clock_template_level")
public class BarClockTemplateLevelDO {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long templateId;
    /** 从 1 开始 */
    private Integer levelNo;
    private Integer smallBlind;
    private Integer bigBlind;
    private Integer ante;
    private Integer durationSec;
    private Integer isBreak;
    private String note;
}
