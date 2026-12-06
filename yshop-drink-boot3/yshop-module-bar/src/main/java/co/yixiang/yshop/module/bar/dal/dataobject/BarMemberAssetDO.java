package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 会员资产账户（唯一键 shop+user+type+item）
 */
@TableName("bar_member_asset")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarMemberAssetDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    private Long userId;
    /** BALANCE/DRINK_CARD/TICKET/CHIP/FRAGMENT */
    private String assetType;
    /** 券种编号，非券种固定 0 */
    private Long itemId;
    /** 数量，单位见 BarAssetType */
    private Long qty;
}
