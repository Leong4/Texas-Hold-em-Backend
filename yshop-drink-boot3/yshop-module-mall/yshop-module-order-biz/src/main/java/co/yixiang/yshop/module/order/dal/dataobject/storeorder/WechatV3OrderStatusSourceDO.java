package co.yixiang.yshop.module.order.dal.dataobject.storeorder;

import lombok.Data;

/** Minimal owner-scoped source for resolving an order after MyBatis logical deletion. */
@Data
public class WechatV3OrderStatusSourceDO {
    private String orderId;
    private Long uid;
    private Long shopId;
    private String payAsset;
    private Integer paid;
    private String outTradeNo;
    private Boolean deleted;
    /** #021 软取消标记（0=正常，1=已取消）。 */
    private Integer cancelStatus;
}
