package co.yixiang.yshop.module.order.dal.dataobject.storeorder;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 订单退款审计记录（#B 退款能力）：微信 V3 与水卡退款统一落库，
 * 覆盖操作人、原因、金额、微信退款单号与结果，供后台查询与导出。
 */
@Data
public class StoreOrderRefundLogDO {

    private Long id;
    private String orderId;
    private Long orderPk;
    private String outRefundNo;
    /** WECHAT_V3 / DRINK_CARD */
    private String channel;
    private Long refundAmountFen;
    private Long amountTotalFen;
    private String refundReason;
    private String refundReasonRemark;
    private Long operatorAdminId;
    private String operatorName;
    /** SUBMITTED / SUCCEEDED / FAILED / MANUAL_REVIEW_REQUIRED */
    private String status;
    private String wechatRefundId;
    private String resultMsg;
    private Long tenantId;
    private String creator;
    private LocalDateTime createTime;
    private String updater;
    private LocalDateTime updateTime;
    private Boolean deleted;
}
