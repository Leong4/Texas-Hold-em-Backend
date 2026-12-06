package co.yixiang.yshop.module.order.dal.dataobject.storeorder;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class WechatV3PaymentDO {
    private Long id;
    private String orderId;
    private String outTradeNo;
    private String appId;
    private String mchId;
    private String payerOpenidHash;
    private Long amountFen;
    private String currency;
    private String status;
    private LocalDateTime expiresAt;
    private String transactionId;
    private String jsapiParameters;
    private LocalDateTime successTime;
    private LocalDateTime nextQueryAt;
    private Integer queryAttempts;
    private String lastErrorCode;
    private LocalDateTime createTime;
    private LocalDateTime updateTime;
}
