package co.yixiang.yshop.module.pay.v3.api;

/** Query a transaction using the order's frozen merchant and application identity. */
public record WechatPaymentQuery(String appId, String mchId, String outTradeNo) {
}
