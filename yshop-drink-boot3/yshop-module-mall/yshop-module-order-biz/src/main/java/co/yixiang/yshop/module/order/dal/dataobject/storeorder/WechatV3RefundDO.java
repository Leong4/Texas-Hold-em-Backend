package co.yixiang.yshop.module.order.dal.dataobject.storeorder;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class WechatV3RefundDO {
    private Long id;
    private String orderId;
    private String outRefundNo;
    private String appId;
    private String mchId;
    private String transactionId;
    private Long refundAmountFen;
    private Long amountTotalFen;
    private String currency;
    private String status;
    private String refundId;
    private LocalDateTime successTime;
    private LocalDateTime nextQueryAt;
    private Integer queryAttempts;
    private String lastErrorCode;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
