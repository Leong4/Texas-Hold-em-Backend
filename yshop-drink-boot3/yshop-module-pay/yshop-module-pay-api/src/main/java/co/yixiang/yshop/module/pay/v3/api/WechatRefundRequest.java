package co.yixiang.yshop.module.pay.v3.api;

/** Frozen, server-derived inputs for a direct-merchant refund. */
public record WechatRefundRequest(
        String appId,
        String mchId,
        String outTradeNo,
        String outRefundNo,
        long refundAmountFen,
        long amountTotalFen,
        String currency,
        String reason) {
}
