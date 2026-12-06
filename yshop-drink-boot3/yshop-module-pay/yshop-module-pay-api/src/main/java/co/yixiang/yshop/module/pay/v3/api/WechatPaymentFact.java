package co.yixiang.yshop.module.pay.v3.api;

import java.time.OffsetDateTime;

/** Normalized, signature-verified payment state from either a query or a notification. */
public record WechatPaymentFact(
        String outTradeNo,
        String transactionId,
        String appId,
        String mchId,
        Long amountTotalFen,
        String currency,
        String tradeState,
        OffsetDateTime successTime) {
}
