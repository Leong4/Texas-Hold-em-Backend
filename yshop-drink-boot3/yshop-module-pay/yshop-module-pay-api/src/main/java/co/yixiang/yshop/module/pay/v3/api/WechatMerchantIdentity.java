package co.yixiang.yshop.module.pay.v3.api;

/** Non-secret merchant identity to freeze on a payment or refund record. */
public record WechatMerchantIdentity(String appId, String mchId) {
}
