package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 资产流水（只追加，不修改）
 */
@TableName("bar_asset_flow")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarAssetFlowDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    private Long userId;
    private String assetType;
    private Long itemId;
    private Long delta;
    private Long afterQty;
    /** RECHARGE/ORDER/GRANT/CONSUME/SETTLE/ADJUST/SCAN */
    private String bizType;
    private Long bizId;
    /** 外部业务请求幂等键；同一门店+会员下必须唯一。 */
    private String requestId;
    private String remark;
}
