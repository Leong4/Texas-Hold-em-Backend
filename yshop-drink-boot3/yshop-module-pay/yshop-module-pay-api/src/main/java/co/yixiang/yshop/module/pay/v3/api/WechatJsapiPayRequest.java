package co.yixiang.yshop.module.pay.v3.api;

import java.time.OffsetDateTime;

/** Frozen, server-derived inputs for a direct-merchant JSAPI order. */
public record WechatJsapiPayRequest(
        String appId,
        String mchId,
        String outTradeNo,
        long amountFen,
        String currency,
        String description,
        String openid,
        OffsetDateTime expiresAt) {

    /** Compatibility constructor for callers that do not set an expiry. */
    public WechatJsapiPayRequest(
            String appId,
            String mchId,
            String outTradeNo,
            long amountFen,
            String currency,
            String description,
            String openid) {
        this(appId, mchId, outTradeNo, amountFen, currency, description, openid, null);
    }
}
