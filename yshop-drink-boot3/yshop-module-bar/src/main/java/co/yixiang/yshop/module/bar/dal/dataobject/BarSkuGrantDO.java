package co.yixiang.yshop.module.bar.dal.dataobject;

import co.yixiang.yshop.framework.mybatis.core.dataobject.BaseDO;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 商品→资产发放配置：该商品支付成功后自动发放的虚拟资产（酒水套餐=券+卡+游戏币的载体）。
 */
@TableName("bar_sku_grant")
@Data
@EqualsAndHashCode(callSuper = true)
public class BarSkuGrantDO extends BaseDO {

    @TableId
    private Long id;
    private Long shopId;
    /** yshop 商品编号（store_order_cart_info.product_id 维度） */
    private Long productId;
    /** BALANCE/DRINK_CARD/TICKET/CHIP/FRAGMENT */
    private String assetType;
    /** 券种编号；非券种固定 0 */
    private Long itemId;
    /** 每件商品发放数量（内部单位，见 BarAssetType） */
    private Long qty;
}
