package co.yixiang.yshop.module.pay.v3.api;

/** Parameters required by wx.requestPayment after a successful JSAPI prepay. */
public record WechatJsapiPayParameters(
        String appId,
        String timeStamp,
        String nonceStr,
        String packageValue,
        String signType,
        String paySign) {
}
