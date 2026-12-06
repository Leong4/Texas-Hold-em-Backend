package co.yixiang.yshop.module.pay.config.handlers;

import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import com.egzosn.pay.ali.api.AliPayConfigStorage;
import com.egzosn.pay.ali.bean.AliPayMessage;
import com.egzosn.pay.common.api.PayService;
import com.egzosn.pay.wx.api.WxPayConfigStorage;
import com.egzosn.pay.wx.bean.WxPayMessage;

import java.math.BigDecimal;
import java.util.Map;

/** Validates channel receipt fields before a notice can be queued. */
final class PayNoticeReceiptSupport {

    private PayNoticeReceiptSupport() {
    }

    static PayNoticeMessage fromWechat(WxPayMessage message, PayService payService) {
        if (message == null || payService == null) {
            throw invalidReceipt();
        }

        Map<String, Object> fields = message.getPayMessage();
        if (!"SUCCESS".equals(message.getResultCode())
                || fields == null
                || !"SUCCESS".equals(stringValue(fields.get("return_code")))) {
            throw invalidReceipt();
        }

        if (!(payService.getPayConfigStorage() instanceof WxPayConfigStorage config)) {
            throw invalidReceipt();
        }

        String orderId = required(message.getOutTradeNo());
        long paidAmountFen = positiveIntegerFen(message.getTotalFee());
        String currency = message.getFeeType();
        if (currency == null) {
            currency = "CNY";
        } else if (currency.isBlank() || !currency.equals(currency.trim())) {
            throw invalidReceipt();
        }
        if (!"CNY".equals(currency)) {
            throw invalidReceipt();
        }

        String transactionId = required(message.getTransactionId());
        String merchantId = required(message.getMchId());
        String appId = required(message.getAppid());
        requireSame(config.getMchId(), merchantId);
        requireSame(config.getAppId(), appId);

        String configuredSubMerchant = optional(config.getSubMchId());
        String notifiedSubMerchant = optional(stringValue(fields.get("sub_mch_id")));
        requireOptionalSame(configuredSubMerchant, notifiedSubMerchant);
        String configuredSubApp = optional(config.getSubAppId());
        String notifiedSubApp = optional(stringValue(fields.get("sub_appid")));
        requireOptionalSame(configuredSubApp, notifiedSubApp);

        if (configuredSubMerchant != null) {
            merchantId = configuredSubMerchant;
        }
        if (configuredSubApp != null) {
            appId = configuredSubApp;
        }

        PayNoticeMessage notice = new PayNoticeMessage();
        notice.setOrderId(orderId);
        notice.setPayType("weixin");
        notice.setPaidAmountFen(paidAmountFen);
        notice.setCurrency(currency);
        notice.setTransactionId(transactionId);
        notice.setMerchantId(merchantId);
        notice.setAppId(appId);
        return notice;
    }

    static PayNoticeMessage fromAlipay(AliPayMessage message, com.egzosn.pay.ali.api.AliPayService payService) {
        if (message == null || payService == null) {
            throw invalidReceipt();
        }
        AliPayConfigStorage config = payService.getPayConfigStorage();
        if (config == null) {
            throw invalidReceipt();
        }

        String orderId = required(message.getOutTradeNo());
        long paidAmountFen = positiveIntegerFen(toFen(message.getTotalAmount()));
        String transactionId = required(message.getTradeNo());
        String merchantId = required(message.getSellerId());
        String appId = required(message.getAppId());

        requireSame(config.getSeller(), merchantId);
        requireSame(config.getAppId(), appId);

        PayNoticeMessage notice = new PayNoticeMessage();
        notice.setOrderId(orderId);
        notice.setPayType("alipay");
        notice.setPaidAmountFen(paidAmountFen);
        notice.setCurrency("CNY");
        notice.setTransactionId(transactionId);
        notice.setMerchantId(merchantId);
        notice.setAppId(appId);
        return notice;
    }

    private static BigDecimal toFen(BigDecimal amountYuan) {
        if (amountYuan == null) {
            throw invalidReceipt();
        }
        try {
            return amountYuan.movePointRight(2);
        } catch (ArithmeticException exception) {
            throw invalidReceipt();
        }
    }

    private static long positiveIntegerFen(BigDecimal amountFen) {
        if (amountFen == null) {
            throw invalidReceipt();
        }
        try {
            long fen = amountFen.longValueExact();
            if (fen <= 0L) {
                throw invalidReceipt();
            }
            return fen;
        } catch (ArithmeticException exception) {
            throw invalidReceipt();
        }
    }

    private static String required(String value) {
        if (value == null || value.isBlank() || !value.equals(value.trim())) {
            throw invalidReceipt();
        }
        return value;
    }

    private static String optional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (!value.equals(value.trim())) {
            throw invalidReceipt();
        }
        return value;
    }

    private static String stringValue(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static void requireSame(String configured, String notified) {
        if (!required(configured).equals(required(notified))) {
            throw invalidReceipt();
        }
    }

    private static void requireOptionalSame(String configured, String notified) {
        String expected = optional(configured);
        String received = optional(notified);
        if (expected == null ? received != null : !expected.equals(received)) {
            throw invalidReceipt();
        }
    }

    private static IllegalArgumentException invalidReceipt() {
        return new IllegalArgumentException("支付渠道回执字段无效");
    }
}
