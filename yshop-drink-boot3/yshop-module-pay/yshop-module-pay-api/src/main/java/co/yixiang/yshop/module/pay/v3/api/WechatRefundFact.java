package co.yixiang.yshop.module.pay.v3.api;

import java.time.OffsetDateTime;

/** Normalized refund state from either a query or a signature-verified notification. */
public record WechatRefundFact(
        String outTradeNo,
        String outRefundNo,
        String refundId,
        String transactionId,
        String appId,
        String mchId,
        long refundAmountFen,
        long amountTotalFen,
        String currency,
        String refundStatus,
        OffsetDateTime successTime) {
}
