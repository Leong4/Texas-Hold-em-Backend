package co.yixiang.yshop.module.pay.v3;

/** Safe error surface: never carries the SDK exception, request, or response body. */
public class WechatV3GatewayException extends RuntimeException {

    private final boolean appIdMerchantMismatch;

    public WechatV3GatewayException(String message) {
        this(message, false);
    }

    public WechatV3GatewayException(String message, boolean appIdMerchantMismatch) {
        super(message);
        this.appIdMerchantMismatch = appIdMerchantMismatch;
    }

    /** True only when the official SDK reports APPID_MCHID_NOT_MATCH; carries no SDK data. */
    public boolean isAppIdMerchantMismatch() {
        return appIdMerchantMismatch;
    }
}
