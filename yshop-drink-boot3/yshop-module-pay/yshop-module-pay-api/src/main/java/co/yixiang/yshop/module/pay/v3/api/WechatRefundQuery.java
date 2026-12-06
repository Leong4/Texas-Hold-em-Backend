package co.yixiang.yshop.module.pay.v3.api;

/** Query a refund using the order's frozen merchant and application identity. */
public record WechatRefundQuery(String appId, String mchId, String outRefundNo) {
}
