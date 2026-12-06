package co.yixiang.yshop.module.pay.v3;

import co.yixiang.yshop.module.pay.v3.api.WechatJsapiPayRequest;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentQuery;
import co.yixiang.yshop.module.pay.v3.api.WechatRefundQuery;
import co.yixiang.yshop.module.pay.v3.api.WechatRefundRequest;
import co.yixiang.yshop.module.pay.v3.api.WechatV3NotificationRequest;
import com.wechat.pay.java.core.exception.ServiceException;
import com.wechat.pay.java.core.notification.NotificationConfig;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.core.notification.RSAPublicKeyNotificationConfig;
import com.wechat.pay.java.service.payments.jsapi.JsapiServiceExtension;
import com.wechat.pay.java.service.payments.jsapi.model.Amount;
import com.wechat.pay.java.service.payments.jsapi.model.CloseOrderRequest;
import com.wechat.pay.java.service.payments.jsapi.model.PrepayRequest;
import com.wechat.pay.java.service.payments.jsapi.model.PrepayWithRequestPaymentResponse;
import com.wechat.pay.java.service.payments.jsapi.model.QueryOrderByOutTradeNoRequest;
import com.wechat.pay.java.service.payments.model.Transaction;
import com.wechat.pay.java.service.payments.model.TransactionAmount;
import com.wechat.pay.java.service.refund.RefundService;
import com.wechat.pay.java.service.refund.model.AmountReq;
import com.wechat.pay.java.service.refund.model.CreateRequest;
import com.wechat.pay.java.service.refund.model.QueryByOutRefundNoRequest;
import com.wechat.pay.java.service.refund.model.Refund;
import com.wechat.pay.java.service.refund.model.Status;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class WechatV3GatewayImplTest {

    private static final String APP_ID = "wx834927bdc3a49fac";
    private static final String MCH_ID = "1900000001";
    private static final String PUBLIC_KEY_ID = "PUB_KEY_ID_0116571234562024052000123400000000";
    private static final String API_V3_KEY = "0123456789abcdef0123456789abcdef";
    private static final String NOW = "2026-10-29T12:34:56+08:00";

    private WechatV3Properties properties;
    private JsapiServiceExtension jsapiService;
    private RefundService refundService;
    private WechatV3GatewayImpl gateway;

    @BeforeEach
    void setUp() {
        properties = enabledProperties();
        jsapiService = mock(JsapiServiceExtension.class);
        refundService = mock(RefundService.class);
        gateway = new WechatV3GatewayImpl(properties, fixedClock(), jsapiService, refundService, null);
    }

    @Test
    void prepayUsesExactIntegerFenAndSdkGeneratedJsapiParameters() {
        PrepayWithRequestPaymentResponse response = new PrepayWithRequestPaymentResponse();
        response.setAppId(APP_ID);
        response.setTimeStamp("1761712496");
        response.setNonceStr("sdk-nonce");
        response.setPackageVal("prepay_id=opaque");
        response.setSignType("RSA");
        response.setPaySign("sdk-signature");
        when(jsapiService.prepayWithRequestPayment(any(PrepayRequest.class))).thenReturn(response);

        var result = gateway.prepay(new WechatJsapiPayRequest(
                APP_ID, MCH_ID, "river-order-1", 123L, "CNY", "上水酒馆订单", "openid-1"));

        ArgumentCaptor<PrepayRequest> captor = ArgumentCaptor.forClass(PrepayRequest.class);
        verify(jsapiService).prepayWithRequestPayment(captor.capture());
        PrepayRequest sdkRequest = captor.getValue();
        assertEquals(APP_ID, sdkRequest.getAppid());
        assertEquals(MCH_ID, sdkRequest.getMchid());
        assertEquals("river-order-1", sdkRequest.getOutTradeNo());
        assertEquals(123, sdkRequest.getAmount().getTotal());
        assertEquals("CNY", sdkRequest.getAmount().getCurrency());
        assertEquals("openid-1", sdkRequest.getPayer().getOpenid());
        assertNull(sdkRequest.getTimeExpire());
        assertEquals("https://shangshui.online/admin-api/pay/wechat/v3/notify/payment", sdkRequest.getNotifyUrl());
        assertEquals(APP_ID, result.appId());
        assertEquals("1761712496", result.timeStamp());
        assertEquals("prepay_id=opaque", result.packageValue());
        assertEquals("sdk-signature", result.paySign());
    }

    @Test
    void prepaySendsFrozenExpiryAsRfc3339() {
        PrepayWithRequestPaymentResponse response = new PrepayWithRequestPaymentResponse();
        response.setAppId(APP_ID);
        response.setTimeStamp("1761712496");
        response.setNonceStr("sdk-nonce");
        response.setPackageVal("prepay_id=opaque");
        response.setSignType("RSA");
        response.setPaySign("sdk-signature");
        when(jsapiService.prepayWithRequestPayment(any(PrepayRequest.class))).thenReturn(response);
        OffsetDateTime expiresAt = OffsetDateTime.parse("2026-10-29T12:45:00+08:00");

        gateway.prepay(new WechatJsapiPayRequest(
                APP_ID, MCH_ID, "river-order-expiring", 123L, "CNY", "上水酒馆订单", "openid-1", expiresAt));

        ArgumentCaptor<PrepayRequest> captor = ArgumentCaptor.forClass(PrepayRequest.class);
        verify(jsapiService).prepayWithRequestPayment(captor.capture());
        assertEquals("2026-10-29T12:45:00+08:00", captor.getValue().getTimeExpire());
    }

    @Test
    void prepayRejectsZeroOverflowWrongCurrencyAndChangedMerchantBeforeNetwork() {
        assertThrows(IllegalArgumentException.class, () -> gateway.prepay(
                new WechatJsapiPayRequest(APP_ID, MCH_ID, "order", 0L, "CNY", "title", "openid")));
        assertThrows(IllegalArgumentException.class, () -> gateway.prepay(
                new WechatJsapiPayRequest(APP_ID, MCH_ID, "order", (long) Integer.MAX_VALUE + 1L, "CNY", "title", "openid")));
        assertThrows(IllegalArgumentException.class, () -> gateway.prepay(
                new WechatJsapiPayRequest(APP_ID, MCH_ID, "order", 100L, "USD", "title", "openid")));
        assertThrows(IllegalArgumentException.class, () -> gateway.prepay(
                new WechatJsapiPayRequest(APP_ID, "another-mch", "order", 100L, "CNY", "title", "openid")));
        verify(jsapiService, never()).prepayWithRequestPayment(any(PrepayRequest.class));
    }

    @Test
    void prepayExposesOnlyTheOfficialAppIdMerchantMismatchCode() {
        String sentinel = "SYNTHETIC_SDK_BODY_AND_MESSAGE_SENTINEL";
        doThrow(new ServiceException(null, 400,
                "{\"code\":\"APPID_MCHID_NOT_MATCH\",\"message\":\"" + sentinel + "\"}"))
                .when(jsapiService).prepayWithRequestPayment(any(PrepayRequest.class));

        WechatV3GatewayException mismatch = assertThrows(WechatV3GatewayException.class, () -> gateway.prepay(
                new WechatJsapiPayRequest(APP_ID, MCH_ID, "order-mismatch", 100L, "CNY", "title", "openid")));

        assertEquals("微信支付下单失败", mismatch.getMessage());
        assertTrue(mismatch.isAppIdMerchantMismatch());
        assertNull(mismatch.getCause());
        assertFalse(mismatch.toString().contains(sentinel));

        doThrow(new ServiceException(null, 400,
                "{\"code\":\"OTHER_ERROR\",\"message\":\"" + sentinel + "\"}"))
                .when(jsapiService).prepayWithRequestPayment(any(PrepayRequest.class));
        WechatV3GatewayException generic = assertThrows(WechatV3GatewayException.class, () -> gateway.prepay(
                new WechatJsapiPayRequest(APP_ID, MCH_ID, "order-generic-error", 100L, "CNY", "title", "openid")));
        assertEquals("微信支付下单失败", generic.getMessage());
        assertFalse(generic.isAppIdMerchantMismatch());
        assertNull(generic.getCause());
        assertFalse(generic.toString().contains(sentinel));
    }

    @Test
    void prepayRejectsNotifyBaseOutsideTheConfiguredHttpsDomainBeforeNetwork() {
        for (String invalidBase : new String[]{
                "http://shangshui.online",
                "https://evil.shangshui.online",
                "https://shangshui.online.evil.example",
                "https://user@shangshui.online",
                "https://shangshui.online/path",
                "https://shangshui.online?next=evil.example"}) {
            WechatV3Properties invalid = enabledProperties();
            invalid.setNotifyBaseUrl(invalidBase);
            WechatV3GatewayImpl invalidGateway = new WechatV3GatewayImpl(
                    invalid, fixedClock(), jsapiService, refundService, null);
            assertThrows(IllegalArgumentException.class, () -> invalidGateway.prepay(
                    new WechatJsapiPayRequest(APP_ID, MCH_ID, "order", 100L, "CNY", "title", "openid")));
        }
        verify(jsapiService, never()).prepayWithRequestPayment(any(PrepayRequest.class));
    }

    @Test
    void queryUsesTheFrozenMerchantAndReturnsTotalNotPayerTotal() {
        Transaction transaction = transaction("river-order-2", "transaction-2", Transaction.TradeStateEnum.SUCCESS);
        transaction.getAmount().setTotal(1000);
        transaction.getAmount().setPayerTotal(800);
        when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class))).thenReturn(transaction);

        var result = gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-2"));

        ArgumentCaptor<QueryOrderByOutTradeNoRequest> captor = ArgumentCaptor.forClass(QueryOrderByOutTradeNoRequest.class);
        verify(jsapiService).queryOrderByOutTradeNo(captor.capture());
        assertEquals("river-order-2", captor.getValue().getOutTradeNo());
        assertEquals(MCH_ID, captor.getValue().getMchid());
        assertEquals(1000L, result.amountTotalFen());
        assertEquals("SUCCESS", result.tradeState());
        assertEquals("transaction-2", result.transactionId());
        assertEquals(OffsetDateTime.parse(NOW), result.successTime());
    }

    @Test
    void notPayAndClosedQueriesAllowOmittedAmountOrCurrencyWithoutInventingValues() {
        for (Transaction.TradeStateEnum state : new Transaction.TradeStateEnum[]{
                Transaction.TradeStateEnum.NOTPAY, Transaction.TradeStateEnum.CLOSED}) {
            Transaction noAmount = transaction("river-order-optional", "transaction-optional", state);
            noAmount.setAmount(null);
            when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class)))
                    .thenReturn(noAmount);

            var absent = gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-optional"));
            assertNull(absent.amountTotalFen());
            assertNull(absent.currency());
            assertEquals(state.name(), absent.tradeState());

            Transaction totalWithoutCurrency = transaction("river-order-optional", "transaction-optional", state);
            totalWithoutCurrency.getAmount().setCurrency(null);
            when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class)))
                    .thenReturn(totalWithoutCurrency);

            var totalOnly = gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-optional"));
            assertEquals(1000L, totalOnly.amountTotalFen());
            assertNull(totalOnly.currency());
            assertEquals(state.name(), totalOnly.tradeState());
        }
    }

    @Test
    void queryStillRejectsMissingSuccessAmountAndEveryProvidedInvalidAmountOrCurrency() {
        Transaction missingSuccessAmount = transaction(
                "river-order-invalid", "transaction-invalid", Transaction.TradeStateEnum.SUCCESS);
        missingSuccessAmount.setAmount(null);
        when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class)))
                .thenReturn(missingSuccessAmount);
        assertThrows(WechatV3GatewayException.class,
                () -> gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-invalid")));

        Transaction missingPayingAmount = transaction(
                "river-order-invalid", "transaction-invalid", Transaction.TradeStateEnum.USERPAYING);
        missingPayingAmount.setAmount(null);
        when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class)))
                .thenReturn(missingPayingAmount);
        assertThrows(WechatV3GatewayException.class,
                () -> gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-invalid")));

        Transaction zeroNotPay = transaction(
                "river-order-invalid", "transaction-invalid", Transaction.TradeStateEnum.NOTPAY);
        zeroNotPay.getAmount().setTotal(0);
        when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class))).thenReturn(zeroNotPay);
        assertThrows(WechatV3GatewayException.class,
                () -> gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-invalid")));

        Transaction negativeClosed = transaction(
                "river-order-invalid", "transaction-invalid", Transaction.TradeStateEnum.CLOSED);
        negativeClosed.getAmount().setTotal(-1);
        when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class)))
                .thenReturn(negativeClosed);
        assertThrows(WechatV3GatewayException.class,
                () -> gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-invalid")));

        Transaction wrongCurrencyClosed = transaction(
                "river-order-invalid", "transaction-invalid", Transaction.TradeStateEnum.CLOSED);
        wrongCurrencyClosed.getAmount().setCurrency("USD");
        when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class)))
                .thenReturn(wrongCurrencyClosed);
        assertThrows(WechatV3GatewayException.class,
                () -> gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-invalid")));

        Transaction blankCurrencyClosed = transaction(
                "river-order-invalid", "transaction-invalid", Transaction.TradeStateEnum.CLOSED);
        blankCurrencyClosed.getAmount().setCurrency("");
        when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class)))
                .thenReturn(blankCurrencyClosed);
        assertThrows(WechatV3GatewayException.class,
                () -> gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-invalid")));
    }

    @Test
    void queryRejectsResponseForDifferentOrderOrMerchant() {
        when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class)))
                .thenReturn(transaction("some-other-order", "transaction-3", Transaction.TradeStateEnum.SUCCESS));
        assertThrows(WechatV3GatewayException.class,
                () -> gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-3")));

        Transaction wrongMch = transaction("river-order-3", "transaction-3", Transaction.TradeStateEnum.SUCCESS);
        wrongMch.setMchid("another-mch");
        when(jsapiService.queryOrderByOutTradeNo(any(QueryOrderByOutTradeNoRequest.class))).thenReturn(wrongMch);
        assertThrows(WechatV3GatewayException.class,
                () -> gateway.query(new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-3")));
    }

    @Test
    void closeUsesFrozenIdentityAndSuppressesSdkErrorDetails() {
        WechatPaymentQuery request = new WechatPaymentQuery(APP_ID, MCH_ID, "river-order-close");
        gateway.close(request);

        ArgumentCaptor<CloseOrderRequest> captor = ArgumentCaptor.forClass(CloseOrderRequest.class);
        verify(jsapiService).closeOrder(captor.capture());
        assertEquals("river-order-close", captor.getValue().getOutTradeNo());
        assertEquals(MCH_ID, captor.getValue().getMchid());

        assertThrows(IllegalArgumentException.class, () -> gateway.close(
                new WechatPaymentQuery(APP_ID, "another-mch", "river-order-close")));
        verify(jsapiService).closeOrder(any(CloseOrderRequest.class));

        doThrow(new RuntimeException("sensitive SDK response body"))
                .when(jsapiService).closeOrder(any(CloseOrderRequest.class));
        WechatV3GatewayException exception = assertThrows(WechatV3GatewayException.class,
                () -> gateway.close(request));
        assertEquals("微信支付订单关单失败", exception.getMessage());
        assertNull(exception.getCause());
    }

    @Test
    void refundUsesFullIntegerFenAndQueryReturnsOriginalTransactionId() {
        when(refundService.create(any(CreateRequest.class))).thenReturn(refund("river-order-4", "river-refund-4", "transaction-4"));
        var fact = gateway.refund(new WechatRefundRequest(
                APP_ID, MCH_ID, "river-order-4", "river-refund-4", 900L, 900L, "CNY", "整单退款"));

        ArgumentCaptor<CreateRequest> captor = ArgumentCaptor.forClass(CreateRequest.class);
        verify(refundService).create(captor.capture());
        CreateRequest sdkRequest = captor.getValue();
        assertEquals("river-order-4", sdkRequest.getOutTradeNo());
        assertEquals("river-refund-4", sdkRequest.getOutRefundNo());
        assertEquals(900L, sdkRequest.getAmount().getRefund());
        assertEquals(900L, sdkRequest.getAmount().getTotal());
        assertEquals("CNY", sdkRequest.getAmount().getCurrency());
        assertEquals("https://shangshui.online/admin-api/pay/wechat/v3/notify/refund", sdkRequest.getNotifyUrl());
        assertEquals("transaction-4", fact.transactionId());

        when(refundService.queryByOutRefundNo(any(QueryByOutRefundNoRequest.class)))
                .thenReturn(refund("river-order-4", "river-refund-4", "transaction-4"));
        var queried = gateway.queryRefund(new WechatRefundQuery(APP_ID, MCH_ID, "river-refund-4"));
        ArgumentCaptor<QueryByOutRefundNoRequest> queryCaptor = ArgumentCaptor.forClass(QueryByOutRefundNoRequest.class);
        verify(refundService).queryByOutRefundNo(queryCaptor.capture());
        assertEquals("river-refund-4", queryCaptor.getValue().getOutRefundNo());
        assertEquals("transaction-4", queried.transactionId());
        assertEquals("SUCCESS", queried.refundStatus());
    }

    @Test
    void refundRejectsPartialAmountAndInvalidChannelStatus() {
        assertThrows(IllegalArgumentException.class, () -> gateway.refund(new WechatRefundRequest(
                APP_ID, MCH_ID, "order", "refund", 99L, 100L, "CNY", "partial")));

        Refund invalidStatus = refund("order", "refund", "transaction");
        invalidStatus.setStatus(null);
        when(refundService.queryByOutRefundNo(any(QueryByOutRefundNoRequest.class))).thenReturn(invalidStatus);
        assertThrows(WechatV3GatewayException.class,
                () -> gateway.queryRefund(new WechatRefundQuery(APP_ID, MCH_ID, "refund")));
    }

    @Test
    void disabledGatewayExposesNoMerchantIdentityOrNetworkOperation() {
        WechatV3Properties disabled = enabledProperties();
        disabled.setEnabled(false);
        WechatV3GatewayImpl disabledGateway = new WechatV3GatewayImpl(disabled);
        assertTrue(!disabledGateway.isEnabled());
        assertThrows(IllegalStateException.class, disabledGateway::merchantIdentity);
        assertThrows(IllegalStateException.class, () -> disabledGateway.prepay(
                new WechatJsapiPayRequest(APP_ID, MCH_ID, "order", 100L, "CNY", "title", "openid")));
        assertThrows(IllegalStateException.class,
                () -> disabledGateway.close(new WechatPaymentQuery(APP_ID, MCH_ID, "order")));
    }

    @Test
    void signedPaymentNotificationVerifiesAndDecryptsUsingPublicKeyId() throws Exception {
        KeyPair keyPair = keyPair();
        NotificationParser parser = parser(keyPair, API_V3_KEY);
        gateway = new WechatV3GatewayImpl(properties, fixedClock(), jsapiService, refundService, parser);
        String resource = "{\"appid\":\"" + APP_ID + "\",\"mchid\":\"" + MCH_ID
                + "\",\"out_trade_no\":\"notify-order\",\"transaction_id\":\"notify-tx\","
                + "\"trade_state\":\"SUCCESS\",\"success_time\":\"" + NOW + "\","
                + "\"amount\":{\"total\":1000,\"payer_total\":800,\"currency\":\"CNY\"}}";
        String body = notificationBody(resource, API_V3_KEY, "transaction");

        var fact = gateway.parsePaymentNotification(signedRequest(keyPair, body, Instant.now(fixedClock()).getEpochSecond(), PUBLIC_KEY_ID));

        assertEquals("notify-order", fact.outTradeNo());
        assertEquals("notify-tx", fact.transactionId());
        assertEquals(1000L, fact.amountTotalFen());
        assertEquals("CNY", fact.currency());
    }

    @Test
    void officialLongPublicKeyIdBuildsSdkClientsWithSyntheticKeys() throws Exception {
        WechatV3GatewayImpl sdkGateway = new WechatV3GatewayImpl(sdkProperties(keyPair()));

        assertTrue(sdkGateway.isEnabled());
    }

    @Test
    void notificationRejectsTamperingWrongPublicKeyIdAndStaleOrFutureTimestamp() throws Exception {
        KeyPair keyPair = keyPair();
        NotificationParser parser = parser(keyPair, API_V3_KEY);
        gateway = new WechatV3GatewayImpl(properties, fixedClock(), jsapiService, refundService, parser);
        String resource = "{\"appid\":\"" + APP_ID + "\",\"mchid\":\"" + MCH_ID
                + "\",\"out_trade_no\":\"notify-order\",\"transaction_id\":\"notify-tx\","
                + "\"trade_state\":\"SUCCESS\",\"success_time\":\"" + NOW + "\","
                + "\"amount\":{\"total\":1000,\"currency\":\"CNY\"}}";
        String body = notificationBody(resource, API_V3_KEY, "transaction");
        long now = Instant.now(fixedClock()).getEpochSecond();

        WechatV3NotificationRequest signed = signedRequest(keyPair, body, now, PUBLIC_KEY_ID);
        WechatV3NotificationRequest tamperedBody = new WechatV3NotificationRequest(
                body + " ", signed.timestamp(), signed.nonce(), signed.serial(), signed.signature(), signed.signatureType());
        assertThrows(IllegalArgumentException.class, () -> gateway.parsePaymentNotification(tamperedBody));
        assertThrows(IllegalArgumentException.class, () -> gateway.parsePaymentNotification(
                signedRequest(keyPair, body, now, "WRONG-PUBLIC-KEY-ID")));
        assertThrows(IllegalArgumentException.class, () -> gateway.parsePaymentNotification(
                signedRequest(keyPair, body, now, "PUB_KEY_ID_" + "0".repeat(32))));
        assertThrows(IllegalArgumentException.class, () -> gateway.parsePaymentNotification(
                signedRequest(keyPair, body, now, "")));
        assertThrows(IllegalArgumentException.class, () -> gateway.parsePaymentNotification(
                signedRequest(keyPair, body, now, PUBLIC_KEY_ID + "\n")));
        assertThrows(IllegalArgumentException.class, () -> gateway.parsePaymentNotification(
                signedRequest(keyPair, body, now - 301, PUBLIC_KEY_ID)));
        assertThrows(IllegalArgumentException.class, () -> gateway.parsePaymentNotification(
                signedRequest(keyPair, body, now + 301, PUBLIC_KEY_ID)));
    }

    @Test
    void notificationRejectsBadAesGcmKeyAndMissingSignatureHeaders() throws Exception {
        KeyPair keyPair = keyPair();
        NotificationParser parser = parser(keyPair, API_V3_KEY);
        gateway = new WechatV3GatewayImpl(properties, fixedClock(), jsapiService, refundService, parser);
        String resource = "{\"appid\":\"" + APP_ID + "\",\"mchid\":\"" + MCH_ID
                + "\",\"out_trade_no\":\"notify-order\",\"transaction_id\":\"notify-tx\","
                + "\"trade_state\":\"SUCCESS\",\"success_time\":\"" + NOW + "\","
                + "\"amount\":{\"total\":1000,\"currency\":\"CNY\"}}";
        String body = notificationBody(resource, "abcdef0123456789abcdef0123456789", "transaction");
        assertThrows(IllegalArgumentException.class, () -> gateway.parsePaymentNotification(
                signedRequest(keyPair, body, Instant.now(fixedClock()).getEpochSecond(), PUBLIC_KEY_ID)));

        WechatV3NotificationRequest missingHeader = new WechatV3NotificationRequest(
                body, "", "nonce-1", PUBLIC_KEY_ID, "not-a-signature", "WECHATPAY2-SHA256-RSA2048");
        assertThrows(IllegalArgumentException.class, () -> gateway.parsePaymentNotification(missingHeader));
    }

    @Test
    void optionalSignatureTypeDefaultsToRsaButUnknownExplicitTypeIsRejected() throws Exception {
        KeyPair keyPair = keyPair();
        NotificationParser parser = parser(keyPair, API_V3_KEY);
        gateway = new WechatV3GatewayImpl(properties, fixedClock(), jsapiService, refundService, parser);
        String resource = "{\"appid\":\"" + APP_ID + "\",\"mchid\":\"" + MCH_ID
                + "\",\"out_trade_no\":\"notify-order\",\"transaction_id\":\"notify-tx\","
                + "\"trade_state\":\"SUCCESS\",\"success_time\":\"" + NOW + "\","
                + "\"amount\":{\"total\":1000,\"currency\":\"CNY\"}}";
        String body = notificationBody(resource, API_V3_KEY, "transaction");
        WechatV3NotificationRequest validWithoutOptionalHeader = signedRequest(
                keyPair, body, Instant.now(fixedClock()).getEpochSecond(), PUBLIC_KEY_ID);
        validWithoutOptionalHeader = new WechatV3NotificationRequest(
                validWithoutOptionalHeader.rawBody(),
                validWithoutOptionalHeader.timestamp(),
                validWithoutOptionalHeader.nonce(),
                validWithoutOptionalHeader.serial(),
                validWithoutOptionalHeader.signature(),
                null);
        assertEquals("notify-tx", gateway.parsePaymentNotification(validWithoutOptionalHeader).transactionId());

        WechatV3NotificationRequest unknownType = new WechatV3NotificationRequest(
                body,
                validWithoutOptionalHeader.timestamp(),
                validWithoutOptionalHeader.nonce(),
                validWithoutOptionalHeader.serial(),
                validWithoutOptionalHeader.signature(),
                "WECHATPAY2-SHA256-RSA2048-UNKNOWN");
        assertThrows(IllegalArgumentException.class, () -> gateway.parsePaymentNotification(unknownType));
    }

    @Test
    void refundNotificationCarriesOriginalTransactionAndRejectsUnknownStatus() throws Exception {
        KeyPair keyPair = keyPair();
        NotificationParser parser = parser(keyPair, API_V3_KEY);
        gateway = new WechatV3GatewayImpl(properties, fixedClock(), jsapiService, refundService, parser);
        String goodResource = refundNotificationResource("SUCCESS");
        var fact = gateway.parseRefundNotification(signedRequest(
                keyPair,
                notificationBody(goodResource, API_V3_KEY, "refund"),
                Instant.now(fixedClock()).getEpochSecond(),
                PUBLIC_KEY_ID));
        assertEquals("refund-tx", fact.transactionId());
        assertEquals("refund-order", fact.outTradeNo());
        assertEquals(1000L, fact.amountTotalFen());

        String badResource = refundNotificationResource("INVALID");
        assertThrows(IllegalArgumentException.class, () -> gateway.parseRefundNotification(signedRequest(
                keyPair,
                notificationBody(badResource, API_V3_KEY, "refund"),
                Instant.now(fixedClock()).getEpochSecond(),
                PUBLIC_KEY_ID)));
    }

    @Test
    void refundNotificationRejectsWrongMerchantEvenWithValidSignatureAndEncryption() throws Exception {
        KeyPair keyPair = keyPair();
        NotificationParser parser = parser(keyPair, API_V3_KEY);
        gateway = new WechatV3GatewayImpl(properties, fixedClock(), jsapiService, refundService, parser);
        String resource = refundNotificationResource("SUCCESS").replace(MCH_ID, "another-mch");
        String body = notificationBody(resource, API_V3_KEY, "refund");

        assertThrows(IllegalArgumentException.class, () -> gateway.parseRefundNotification(signedRequest(
                keyPair, body, Instant.now(fixedClock()).getEpochSecond(), PUBLIC_KEY_ID)));
    }

    private static WechatV3Properties enabledProperties() {
        WechatV3Properties value = new WechatV3Properties();
        value.setEnabled(true);
        value.setAppId(APP_ID);
        value.setMerchantId(MCH_ID);
        value.setPublicKeyId(PUBLIC_KEY_ID);
        value.setNotifyBaseUrl("https://shangshui.online");
        return value;
    }

    private static WechatV3Properties sdkProperties(KeyPair keyPair) {
        WechatV3Properties value = enabledProperties();
        value.setMerchantSerialNumber("ABCD1234EF");
        value.setPrivateKeyPem(pem("PRIVATE KEY", keyPair.getPrivate().getEncoded()));
        value.setApiV3Key(API_V3_KEY);
        value.setPublicKeyPem(pem("PUBLIC KEY", keyPair.getPublic().getEncoded()));
        return value;
    }

    private static String pem(String label, byte[] encoded) {
        return "-----BEGIN " + label + "-----\n"
                + Base64.getEncoder().encodeToString(encoded)
                + "\n-----END " + label + "-----";
    }

    private static Transaction transaction(String orderNo, String txId, Transaction.TradeStateEnum state) {
        Transaction transaction = new Transaction();
        transaction.setAppid(APP_ID);
        transaction.setMchid(MCH_ID);
        transaction.setOutTradeNo(orderNo);
        transaction.setTransactionId(txId);
        transaction.setTradeState(state);
        transaction.setSuccessTime(NOW);
        TransactionAmount amount = new TransactionAmount();
        amount.setTotal(1000);
        amount.setPayerTotal(1000);
        amount.setCurrency("CNY");
        transaction.setAmount(amount);
        return transaction;
    }

    private static Refund refund(String orderNo, String refundNo, String txId) {
        Refund refund = new Refund();
        refund.setOutTradeNo(orderNo);
        refund.setOutRefundNo(refundNo);
        refund.setRefundId("wx-refund-id");
        refund.setTransactionId(txId);
        refund.setSuccessTime(NOW);
        refund.setStatus(Status.SUCCESS);
        com.wechat.pay.java.service.refund.model.Amount amount = new com.wechat.pay.java.service.refund.model.Amount();
        amount.setRefund(900L);
        amount.setTotal(900L);
        amount.setCurrency("CNY");
        refund.setAmount(amount);
        return refund;
    }

    private static Clock fixedClock() {
        return Clock.fixed(Instant.parse("2026-10-29T04:34:56Z"), ZoneOffset.UTC);
    }

    private static KeyPair keyPair() throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        return generator.generateKeyPair();
    }

    private static NotificationParser parser(KeyPair keyPair, String apiV3Key) {
        NotificationConfig config = new RSAPublicKeyNotificationConfig.Builder()
                .publicKey(keyPair.getPublic())
                .publicKeyId(PUBLIC_KEY_ID)
                .apiV3Key(apiV3Key)
                .build();
        return new NotificationParser(config);
    }

    private static WechatV3NotificationRequest signedRequest(
            KeyPair keyPair, String body, long timestamp, String serial) throws Exception {
        String nonce = "123456789012";
        String message = timestamp + "\n" + nonce + "\n" + body + "\n";
        Signature signer = Signature.getInstance("SHA256withRSA");
        signer.initSign(keyPair.getPrivate());
        signer.update(message.getBytes(StandardCharsets.UTF_8));
        String signature = Base64.getEncoder().encodeToString(signer.sign());
        return new WechatV3NotificationRequest(
                body,
                Long.toString(timestamp),
                nonce,
                serial,
                signature,
                "WECHATPAY2-SHA256-RSA2048");
    }

    private static String notificationBody(String resourceJson, String key, String resourceType) throws Exception {
        String nonce = "abcdefghijkl";
        String associatedData = "refund".equals(resourceType) ? "" : "transaction";
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,
                new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "AES"),
                new GCMParameterSpec(128, nonce.getBytes(StandardCharsets.UTF_8)));
        if (!associatedData.isEmpty()) {
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
        }
        String ciphertext = Base64.getEncoder().encodeToString(cipher.doFinal(resourceJson.getBytes(StandardCharsets.UTF_8)));
        return "{\"id\":\"event-id\",\"create_time\":\"" + NOW
                + "\",\"event_type\":\"" + ("refund".equals(resourceType) ? "REFUND.SUCCESS" : "TRANSACTION.SUCCESS")
                + "\",\"resource_type\":\"encrypt-resource\",\"resource\":{"
                + "\"algorithm\":\"AEAD_AES_256_GCM\",\"ciphertext\":\"" + ciphertext
                + "\",\"original_type\":\"" + resourceType + "\",\"associated_data\":\""
                + associatedData + "\",\"nonce\":\"" + nonce + "\"}}";
    }

    private static String refundNotificationResource(String status) {
        return "{\"mchid\":\"" + MCH_ID + "\",\"refund_id\":\"refund-id\",\"out_refund_no\":\"refund-no\","
                + "\"transaction_id\":\"refund-tx\",\"out_trade_no\":\"refund-order\","
                + "\"success_time\":\"" + NOW + "\",\"refund_status\":\"" + status + "\","
                + "\"amount\":{\"total\":1000,\"refund\":1000,\"currency\":\"CNY\"}}";
    }
}
