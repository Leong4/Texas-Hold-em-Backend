package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 段位天梯配置（按赛季隔离）
 */
@TableName("bar_tier_config")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarTierConfigDO extends BaseDO {

    @TableId
    private Long id;
    private Long seasonId;
    /** 段位分门槛 */
    private Integer threshold;
    private String name;
    /** 礼包描述（展示用） */
    private String giftDesc;
    /** 礼包发放清单 JSON，如 {"DRINK_CARD":30,"CHIP":2000} */
    private String giftJson;
}
