package co.yixiang.yshop.module.pay.config.handlers;

import co.yixiang.yshop.module.pay.mq.message.PayNoticeMessage;
import co.yixiang.yshop.module.pay.mq.producer.PayNoticeProducer;
import com.egzosn.pay.ali.api.AliPayConfigStorage;
import com.egzosn.pay.ali.api.AliPayService;
import com.egzosn.pay.ali.bean.AliPayMessage;
import com.egzosn.pay.wx.api.WxPayConfigStorage;
import com.egzosn.pay.wx.api.WxPayService;
import com.egzosn.pay.wx.bean.WxPayMessage;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PayNoticeMessageHandlerTest {

    @Test
    void wechatEnqueuesTotalFeeInFenAndDefaultsMissingFeeTypeToCny() throws Exception {
        RecordingProducer producer = new RecordingProducer();
        Map<String, Object> fields = wechatFields("12345");
        fields.put("cash_fee", "1");

        new WxPayMessageHandler(producer).handle(WxPayMessage.create(fields), Map.of(), wxPayService());

        assertEquals(1, producer.notices.size());
        PayNoticeMessage notice = producer.notices.get(0);
        assertEquals("12345", notice.getOrderId());
        assertEquals("weixin", notice.getPayType());
        assertEquals(12345L, notice.getPaidAmountFen());
        assertEquals("CNY", notice.getCurrency());
        assertEquals("wx-transaction", notice.getTransactionId());
        assertEquals("wx-merchant", notice.getMerchantId());
        assertEquals("wx-app", notice.getAppId());
    }

    @Test
    void wechatRejectsUnsuccessfulIncompleteInvalidAndMismatchedReceipts() throws Exception {
        Map<String, Object> unsuccessful = wechatFields("100");
        unsuccessful.put("result_code", "FAIL");
        assertWechatRejected(unsuccessful);

        Map<String, Object> wrongReturnCode = wechatFields("100");
        wrongReturnCode.put("return_code", "FAIL");
        assertWechatRejected(wrongReturnCode);

        for (String invalidFen : new String[]{null, "1.5", "-1", "9223372036854775808", "0"}) {
            Map<String, Object> invalidAmount = wechatFields("100");
            if (invalidFen == null) {
                invalidAmount.remove("total_fee");
            } else {
                invalidAmount.put("total_fee", invalidFen);
            }
            assertWechatRejected(invalidAmount);
        }

        Map<String, Object> unsupportedCurrency = wechatFields("100");
        unsupportedCurrency.put("fee_type", "USD");
        assertWechatRejected(unsupportedCurrency);

        Map<String, Object> missingTransaction = wechatFields("100");
        missingTransaction.remove("transaction_id");
        assertWechatRejected(missingTransaction);

        Map<String, Object> wrongMerchant = wechatFields("100");
        wrongMerchant.put("mch_id", "other-merchant");
        assertWechatRejected(wrongMerchant);

        Map<String, Object> wrongApp = wechatFields("100");
        wrongApp.put("appid", "other-app");
        assertWechatRejected(wrongApp);

        Map<String, Object> missingOrder = wechatFields("100");
        missingOrder.remove("out_trade_no");
        assertWechatRejected(missingOrder);

        Map<String, Object> paddedOrder = wechatFields("100");
        paddedOrder.put("out_trade_no", " 12345 ");
        assertWechatRejected(paddedOrder);
    }

    @Test
    void alipayConvertsYuanToExactFen() throws Exception {
        RecordingProducer producer = new RecordingProducer();

        new AliPayMessageHandler(producer).handle(AliPayMessage.create(alipayFields("12.34")), Map.of(), aliPayService());

        assertEquals(1, producer.notices.size());
        PayNoticeMessage notice = producer.notices.get(0);
        assertEquals("alipay", notice.getPayType());
        assertEquals(1234L, notice.getPaidAmountFen());
        assertEquals("CNY", notice.getCurrency());
        assertEquals("ali-transaction", notice.getTransactionId());
        assertEquals("ali-seller", notice.getMerchantId());
        assertEquals("ali-app", notice.getAppId());
    }

    @Test
    void alipayRejectsUnsuccessfulIncompleteInvalidAndMismatchedReceipts() throws Exception {
        Map<String, Object> unsuccessful = alipayFields("1.00");
        unsuccessful.put("trade_status", "TRADE_CLOSED");
        assertAlipayRejected(unsuccessful);

        for (String amount : new String[]{null, "1.001", "-0.01", "92233720368547758.08", "0.00"}) {
            Map<String, Object> invalidAmount = alipayFields("1.00");
            if (amount == null) {
                invalidAmount.remove("total_amount");
            } else {
                invalidAmount.put("total_amount", amount);
            }
            assertAlipayRejected(invalidAmount);
        }

        Map<String, Object> missingTransaction = alipayFields("1.00");
        missingTransaction.remove("trade_no");
        assertAlipayRejected(missingTransaction);

        Map<String, Object> wrongSeller = alipayFields("1.00");
        wrongSeller.put("seller_id", "other-seller");
        assertAlipayRejected(wrongSeller);

        Map<String, Object> wrongApp = alipayFields("1.00");
        wrongApp.put("app_id", "other-app");
        assertAlipayRejected(wrongApp);

        Map<String, Object> missingOrder = alipayFields("1.00");
        missingOrder.remove("out_trade_no");
        assertAlipayRejected(missingOrder);

        Map<String, Object> paddedOrder = alipayFields("1.00");
        paddedOrder.put("out_trade_no", " 12345 ");
        assertAlipayRejected(paddedOrder);
    }

    private static void assertWechatRejected(Map<String, Object> fields) throws Exception {
        RecordingProducer producer = new RecordingProducer();
        new WxPayMessageHandler(producer).handle(WxPayMessage.create(fields), Map.of(), wxPayService());
        assertTrue(producer.notices.isEmpty());
    }

    private static void assertAlipayRejected(Map<String, Object> fields) throws Exception {
        RecordingProducer producer = new RecordingProducer();
        new AliPayMessageHandler(producer).handle(AliPayMessage.create(fields), Map.of(), aliPayService());
        assertTrue(producer.notices.isEmpty());
    }

    private static WxPayService wxPayService() {
        WxPayConfigStorage config = new WxPayConfigStorage();
        config.setAppId("wx-app");
        config.setMchId("wx-merchant");
        return new WxPayService(config);
    }

    private static AliPayService aliPayService() {
        AliPayConfigStorage config = new AliPayConfigStorage();
        config.setAppId("ali-app");
        config.setSeller("ali-seller");
        return new AliPayService(config);
    }

    private static Map<String, Object> wechatFields(String totalFeeFen) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("return_code", "SUCCESS");
        fields.put("result_code", "SUCCESS");
        fields.put("out_trade_no", "12345");
        fields.put("appid", "wx-app");
        fields.put("mch_id", "wx-merchant");
        fields.put("total_fee", totalFeeFen);
        fields.put("transaction_id", "wx-transaction");
        return fields;
    }

    private static Map<String, Object> alipayFields(String totalAmountYuan) {
        Map<String, Object> fields = new HashMap<>();
        fields.put("trade_status", "TRADE_SUCCESS");
        fields.put("out_trade_no", "12345");
        fields.put("app_id", "ali-app");
        fields.put("seller_id", "ali-seller");
        fields.put("total_amount", totalAmountYuan);
        fields.put("trade_no", "ali-transaction");
        return fields;
    }

    private static final class RecordingProducer extends PayNoticeProducer {
        private final List<PayNoticeMessage> notices = new ArrayList<>();

        @Override
        public void sendPayNoticeMessage(PayNoticeMessage notice) {
            notices.add(notice);
        }
    }
}
