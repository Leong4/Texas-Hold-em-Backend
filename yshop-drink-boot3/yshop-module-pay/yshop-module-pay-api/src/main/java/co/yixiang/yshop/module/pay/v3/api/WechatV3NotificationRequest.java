package co.yixiang.yshop.module.pay.v3.api;

/** Raw HTTP callback fields. The body must be passed unchanged for signature verification. */
public record WechatV3NotificationRequest(
        String rawBody,
        String timestamp,
        String nonce,
        String serial,
        String signature,
        String signatureType) {
}
