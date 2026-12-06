package co.yixiang.yshop.module.pay.v3.api;

/**
 * Direct-merchant WeChat Pay API v3 boundary. Implementations own transport signing,
 * response verification, callback signature verification, and callback decryption.
 */
public interface WechatV3Gateway {

    /** True only when the explicit feature gate is enabled. */
    boolean isEnabled();

    /** Configured public merchant identity. Throws while the gateway is disabled. */
    WechatMerchantIdentity merchantIdentity();

    WechatJsapiPayParameters prepay(WechatJsapiPayRequest request);

    WechatPaymentFact query(WechatPaymentQuery request);

    /** Requests closure of the frozen merchant order. Callers must query afterward before changing order state. */
    void close(WechatPaymentQuery request);

    WechatRefundFact refund(WechatRefundRequest request);

    WechatRefundFact queryRefund(WechatRefundQuery request);

    WechatPaymentFact parsePaymentNotification(WechatV3NotificationRequest request);

    WechatRefundFact parseRefundNotification(WechatV3NotificationRequest request);
}
