package co.yixiang.yshop.module.pay.v3;

import co.yixiang.yshop.module.pay.v3.api.WechatJsapiPayParameters;
import co.yixiang.yshop.module.pay.v3.api.WechatJsapiPayRequest;
import co.yixiang.yshop.module.pay.v3.api.WechatMerchantIdentity;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentFact;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentQuery;
import co.yixiang.yshop.module.pay.v3.api.WechatRefundFact;
import co.yixiang.yshop.module.pay.v3.api.WechatRefundQuery;
import co.yixiang.yshop.module.pay.v3.api.WechatRefundRequest;
import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import co.yixiang.yshop.module.pay.v3.api.WechatV3NotificationRequest;
import com.wechat.pay.java.core.Config;
import com.wechat.pay.java.core.RSAPublicKeyConfig;
import com.wechat.pay.java.core.exception.ServiceException;
import com.wechat.pay.java.core.notification.NotificationConfig;
import com.wechat.pay.java.core.notification.NotificationParser;
import com.wechat.pay.java.core.notification.RSAPublicKeyNotificationConfig;
import com.wechat.pay.java.core.notification.RequestParam;
import com.wechat.pay.java.core.util.PemUtil;
import com.wechat.pay.java.service.payments.jsapi.JsapiServiceExtension;
import com.wechat.pay.java.service.payments.jsapi.model.Amount;
import com.wechat.pay.java.service.payments.jsapi.model.CloseOrderRequest;
import com.wechat.pay.java.service.payments.jsapi.model.Payer;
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
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URI;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/** WeChat Pay API v3 direct-merchant adapter using the official SDK. */
@Service
public class WechatV3GatewayImpl implements WechatV3Gateway {

    private static final String CNY = "CNY";
    private static final String SIGNATURE_TYPE = "WECHATPAY2-SHA256-RSA2048";
    private static final int MAX_CALLBACK_BYTES = 1_100_000;
    private static final Duration MAX_CALLBACK_AGE = Duration.ofSeconds(300);
    private static final Pattern NUMERIC_TIMESTAMP = Pattern.compile("[0-9]{1,20}");
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9._~_+/=-]{1,1024}");
    private static final Pattern PUBLIC_KEY_ID = Pattern.compile("PUB_KEY_ID_[0-9]+");
    private static final Set<String> PAYMENT_STATES = Set.of(
            "SUCCESS", "REFUND", "NOTPAY", "CLOSED", "REVOKED", "USERPAYING", "PAYERROR", "ACCEPT");
    private static final Set<String> REFUND_STATES = Set.of("SUCCESS", "CLOSED", "PROCESSING", "ABNORMAL");

    private final WechatV3Properties properties;
    private final Clock clock;
    private final JsapiServiceExtension jsapiService;
    private final RefundService refundService;
    private final NotificationParser notificationParser;

    @Autowired
    public WechatV3GatewayImpl(WechatV3Properties properties) {
        this(properties, Clock.systemUTC(), sdkClients(properties));
    }

    private WechatV3GatewayImpl(WechatV3Properties properties, Clock clock, SdkClients sdkClients) {
        this.properties = Objects.requireNonNull(properties);
        this.clock = Objects.requireNonNull(clock);
        this.jsapiService = sdkClients.jsapiService();
        this.refundService = sdkClients.refundService();
        this.notificationParser = sdkClients.notificationParser();
    }

    /** Test seam for local SDK/crypto tests; the production constructor always builds the official SDK clients. */
    WechatV3GatewayImpl(
            WechatV3Properties properties,
            Clock clock,
            JsapiServiceExtension jsapiService,
            RefundService refundService,
            NotificationParser notificationParser) {
        this.properties = Objects.requireNonNull(properties);
        this.clock = Objects.requireNonNull(clock);
        this.jsapiService = jsapiService;
        this.refundService = refundService;
        this.notificationParser = notificationParser;
    }

    @Override
    public boolean isEnabled() {
        return properties.isEnabled();
    }

    @Override
    public WechatMerchantIdentity merchantIdentity() {
        requireEnabled();
        return new WechatMerchantIdentity(required(properties.getAppId()), required(properties.getMerchantId()));
    }

    @Override
    public WechatJsapiPayParameters prepay(WechatJsapiPayRequest request) {
        requireEnabled();
        Objects.requireNonNull(request, "微信支付参数缺失");
        requireFrozenIdentity(request.appId(), request.mchId());
        required(request.outTradeNo());
        required(request.openid());
        String description = required(request.description());
        if (description.getBytes(StandardCharsets.UTF_8).length > 127) {
            throw new IllegalArgumentException("微信支付商品描述无效");
        }
        requireCny(request.currency());
        int totalFen = positiveIntFen(request.amountFen());

        PrepayRequest sdkRequest = new PrepayRequest();
        sdkRequest.setAppid(properties.getAppId());
        sdkRequest.setMchid(properties.getMerchantId());
        sdkRequest.setOutTradeNo(request.outTradeNo());
        sdkRequest.setDescription(description);
        sdkRequest.setNotifyUrl(paymentNotifyUrl());
        if (request.expiresAt() != null) {
            sdkRequest.setTimeExpire(DateTimeFormatter.ISO_OFFSET_DATE_TIME.format(request.expiresAt()));
        }
        Amount amount = new Amount();
        amount.setTotal(totalFen);
        amount.setCurrency(CNY);
        sdkRequest.setAmount(amount);
        Payer payer = new Payer();
        payer.setOpenid(request.openid());
        sdkRequest.setPayer(payer);

        try {
            PrepayWithRequestPaymentResponse response = jsapiService.prepayWithRequestPayment(sdkRequest);
            if (response == null || !properties.getAppId().equals(response.getAppId())) {
                throw new IllegalStateException();
            }
            return new WechatJsapiPayParameters(
                    response.getAppId(),
                    required(response.getTimeStamp()),
                    required(response.getNonceStr()),
                    required(response.getPackageVal()),
                    required(response.getSignType()),
                    required(response.getPaySign()));
        } catch (ServiceException exception) {
            throw new WechatV3GatewayException(
                    "微信支付下单失败", "APPID_MCHID_NOT_MATCH".equals(exception.getErrorCode()));
        } catch (RuntimeException exception) {
            throw new WechatV3GatewayException("微信支付下单失败");
        }
    }

    @Override
    public WechatPaymentFact query(WechatPaymentQuery request) {
        requireEnabled();
        Objects.requireNonNull(request, "微信支付查询参数缺失");
        requireFrozenIdentity(request.appId(), request.mchId());
        String outTradeNo = required(request.outTradeNo());
        QueryOrderByOutTradeNoRequest sdkRequest = new QueryOrderByOutTradeNoRequest();
        sdkRequest.setOutTradeNo(outTradeNo);
        sdkRequest.setMchid(properties.getMerchantId());
        try {
            Transaction transaction = jsapiService.queryOrderByOutTradeNo(sdkRequest);
            return paymentFact(transaction, outTradeNo, true);
        } catch (WechatV3GatewayException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new WechatV3GatewayException("微信支付订单查询失败");
        }
    }

    @Override
    public void close(WechatPaymentQuery request) {
        requireEnabled();
        Objects.requireNonNull(request, "微信支付关单参数缺失");
        requireFrozenIdentity(request.appId(), request.mchId());
        CloseOrderRequest sdkRequest = new CloseOrderRequest();
        sdkRequest.setOutTradeNo(required(request.outTradeNo()));
        sdkRequest.setMchid(properties.getMerchantId());
        try {
            jsapiService.closeOrder(sdkRequest);
        } catch (RuntimeException exception) {
            throw new WechatV3GatewayException("微信支付订单关单失败");
        }
    }

    @Override
    public WechatRefundFact refund(WechatRefundRequest request) {
        requireEnabled();
        Objects.requireNonNull(request, "微信退款参数缺失");
        requireFrozenIdentity(request.appId(), request.mchId());
        String outTradeNo = required(request.outTradeNo());
        String outRefundNo = required(request.outRefundNo());
        requireCny(request.currency());
        if (request.amountTotalFen() <= 0 || request.refundAmountFen() <= 0
                || request.refundAmountFen() != request.amountTotalFen()) {
            throw new IllegalArgumentException("微信退款金额无效");
        }
        String reason = optional(request.reason());
        if (reason != null && reason.getBytes(StandardCharsets.UTF_8).length > 80) {
            throw new IllegalArgumentException("微信退款原因无效");
        }

        AmountReq amount = new AmountReq();
        amount.setRefund(request.refundAmountFen());
        amount.setTotal(request.amountTotalFen());
        amount.setCurrency(CNY);
        CreateRequest sdkRequest = new CreateRequest();
        sdkRequest.setOutTradeNo(outTradeNo);
        sdkRequest.setOutRefundNo(outRefundNo);
        sdkRequest.setReason(reason);
        sdkRequest.setNotifyUrl(refundNotifyUrl());
        sdkRequest.setAmount(amount);
        try {
            Refund result = refundService.create(sdkRequest);
            return refundFact(result, outTradeNo, outRefundNo);
        } catch (WechatV3GatewayException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new WechatV3GatewayException("微信退款请求失败");
        }
    }

    @Override
    public WechatRefundFact queryRefund(WechatRefundQuery request) {
        requireEnabled();
        Objects.requireNonNull(request, "微信退款查询参数缺失");
        requireFrozenIdentity(request.appId(), request.mchId());
        String outRefundNo = required(request.outRefundNo());
        QueryByOutRefundNoRequest sdkRequest = new QueryByOutRefundNoRequest();
        sdkRequest.setOutRefundNo(outRefundNo);
        try {
            Refund result = refundService.queryByOutRefundNo(sdkRequest);
            return refundFact(result, null, outRefundNo);
        } catch (WechatV3GatewayException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new WechatV3GatewayException("微信退款查询失败");
        }
    }

    @Override
    public WechatPaymentFact parsePaymentNotification(WechatV3NotificationRequest request) {
        requireEnabled();
        RequestParam sdkRequest = signedRequest(request);
        try {
            Transaction transaction = notificationParser.parse(sdkRequest, Transaction.class);
            return paymentFact(transaction, null, false);
        } catch (RuntimeException exception) {
            throw notificationRejected();
        }
    }

    @Override
    public WechatRefundFact parseRefundNotification(WechatV3NotificationRequest request) {
        requireEnabled();
        RequestParam sdkRequest = signedRequest(request);
        try {
            Map<?, ?> notification = notificationParser.parse(sdkRequest, Map.class);
            return refundFact(notification);
        } catch (RuntimeException exception) {
            throw notificationRejected();
        }
    }

    private WechatPaymentFact paymentFact(Transaction transaction, String expectedOutTradeNo, boolean fromQuery) {
        if (transaction == null
                || !properties.getAppId().equals(transaction.getAppid())
                || !properties.getMerchantId().equals(transaction.getMchid())) {
            throw invalidChannelFacts();
        }
        String outTradeNo = required(transaction.getOutTradeNo());
        if (expectedOutTradeNo != null && !expectedOutTradeNo.equals(outTradeNo)) {
            throw invalidChannelFacts();
        }
        Transaction.TradeStateEnum tradeStateEnum = transaction.getTradeState();
        if (tradeStateEnum == null || !PAYMENT_STATES.contains(tradeStateEnum.name())) {
            throw invalidChannelFacts();
        }
        String tradeState = tradeStateEnum.name();
        boolean optionalQueryAmount = fromQuery && Set.of("NOTPAY", "CLOSED").contains(tradeState);
        TransactionAmount amount = transaction.getAmount();
        Integer totalFen = amount == null ? null : amount.getTotal();
        String currency = amount == null ? null : amount.getCurrency();
        if (totalFen != null && totalFen <= 0) {
            throw invalidChannelFacts();
        }
        if (currency != null && !CNY.equals(currency)) {
            throw invalidChannelFacts();
        }
        if (!optionalQueryAmount && (totalFen == null || !CNY.equals(currency))) {
            throw invalidChannelFacts();
        }
        String transactionId = optional(transaction.getTransactionId());
        OffsetDateTime successTime = parseTime(transaction.getSuccessTime());
        if ("SUCCESS".equals(tradeState)
                && (transactionId == null || successTime == null)) {
            throw invalidChannelFacts();
        }
        if (!fromQuery && !"SUCCESS".equals(tradeState)) {
            throw invalidChannelFacts();
        }
        return new WechatPaymentFact(
                outTradeNo,
                transactionId,
                properties.getAppId(),
                properties.getMerchantId(),
                totalFen == null ? null : totalFen.longValue(),
                currency,
                tradeState,
                successTime);
    }

    private WechatRefundFact refundFact(Refund result, String expectedOutTradeNo, String expectedOutRefundNo) {
        if (result == null) {
            throw invalidChannelFacts();
        }
        String outTradeNo = required(result.getOutTradeNo());
        String outRefundNo = required(result.getOutRefundNo());
        if ((expectedOutTradeNo != null && !expectedOutTradeNo.equals(outTradeNo))
                || (expectedOutRefundNo != null && !expectedOutRefundNo.equals(outRefundNo))) {
            throw invalidChannelFacts();
        }
        com.wechat.pay.java.service.refund.model.Amount amount = result.getAmount();
        if (amount == null || amount.getRefund() == null || amount.getTotal() == null
                || amount.getRefund() <= 0 || amount.getTotal() <= 0
                || amount.getRefund() > amount.getTotal()) {
            throw invalidChannelFacts();
        }
        requireCny(amount.getCurrency());
        if (result.getStatus() == null || !REFUND_STATES.contains(result.getStatus().name())) {
            throw invalidChannelFacts();
        }
        String transactionId = required(result.getTransactionId());
        OffsetDateTime successTime = parseTime(result.getSuccessTime());
        return new WechatRefundFact(
                outTradeNo,
                outRefundNo,
                required(result.getRefundId()),
                transactionId,
                properties.getAppId(),
                properties.getMerchantId(),
                amount.getRefund(),
                amount.getTotal(),
                CNY,
                result.getStatus().name(),
                successTime);
    }

    private WechatRefundFact refundFact(Map<?, ?> notification) {
        if (notification == null || !properties.getMerchantId().equals(stringField(notification, "mchid"))) {
            throw invalidChannelFacts();
        }
        String outTradeNo = stringField(notification, "out_trade_no");
        String outRefundNo = stringField(notification, "out_refund_no");
        String transactionId = stringField(notification, "transaction_id");
        String refundId = stringField(notification, "refund_id");
        String status = stringField(notification, "refund_status");
        Object amountValue = notification.get("amount");
        if (!(amountValue instanceof Map<?, ?> amount)) {
            throw invalidChannelFacts();
        }
        long totalFen = integerField(amount, "total");
        long refundFen = integerField(amount, "refund");
        if (refundFen <= 0 || totalFen <= 0 || refundFen > totalFen) {
            throw invalidChannelFacts();
        }
        if (!REFUND_STATES.contains(status)) {
            throw invalidChannelFacts();
        }
        return new WechatRefundFact(
                outTradeNo,
                outRefundNo,
                refundId,
                transactionId,
                properties.getAppId(),
                properties.getMerchantId(),
                refundFen,
                totalFen,
                CNY,
                status,
                parseTime(optionalStringField(notification, "success_time")));
    }

    private RequestParam signedRequest(WechatV3NotificationRequest request) {
        if (request == null) {
            throw notificationRejected();
        }
        String body = request.rawBody();
        String timestamp = requiredNoticeField(request.timestamp(), 20);
        String nonce = requiredNoticeField(request.nonce(), 128);
        String serial = requiredNoticeField(request.serial(), 128);
        String signature = requiredNoticeField(request.signature(), 1024);
        String signatureType = request.signatureType() == null
                ? SIGNATURE_TYPE
                : requiredNoticeField(request.signatureType(), 64);
        if (body == null || body.isBlank()
                || body.getBytes(StandardCharsets.UTF_8).length > MAX_CALLBACK_BYTES
                || !NUMERIC_TIMESTAMP.matcher(timestamp).matches()
                || !TOKEN.matcher(nonce).matches()
                || !TOKEN.matcher(serial).matches()
                || !TOKEN.matcher(signature).matches()
                || !SIGNATURE_TYPE.equals(signatureType)
                || !PUBLIC_KEY_ID.matcher(serial).matches()
                || !required(properties.getPublicKeyId()).equals(serial)) {
            throw notificationRejected();
        }
        try {
            long epochSeconds = Long.parseLong(timestamp);
            Instant signedAt = Instant.ofEpochSecond(epochSeconds);
            Duration skew = Duration.between(clock.instant(), signedAt).abs();
            if (skew.compareTo(MAX_CALLBACK_AGE) > 0) {
                throw notificationRejected();
            }
            Base64.getDecoder().decode(signature);
        } catch (RuntimeException exception) {
            throw notificationRejected();
        }
        return new RequestParam.Builder()
                .serialNumber(serial)
                .timestamp(timestamp)
                .nonce(nonce)
                .signature(signature)
                .signType(signatureType)
                .body(body)
                .build();
    }

    private void requireFrozenIdentity(String appId, String mchId) {
        if (!required(properties.getAppId()).equals(required(appId))
                || !required(properties.getMerchantId()).equals(required(mchId))) {
            throw new IllegalArgumentException("微信支付商户身份不匹配");
        }
    }

    private static int positiveIntFen(long fen) {
        if (fen <= 0 || fen > Integer.MAX_VALUE) {
            throw new IllegalArgumentException("微信支付金额无效");
        }
        return Math.toIntExact(fen);
    }

    private static String paymentNotifyUrl(WechatV3Properties properties) {
        return normalizeNotifyBase(properties.getNotifyBaseUrl()) + "/admin-api/pay/wechat/v3/notify/payment";
    }

    private String paymentNotifyUrl() {
        return paymentNotifyUrl(properties);
    }

    private String refundNotifyUrl() {
        return normalizeNotifyBase(properties.getNotifyBaseUrl()) + "/admin-api/pay/wechat/v3/notify/refund";
    }

    private static String normalizeNotifyBase(String value) {
        try {
            URI uri = URI.create(required(value));
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || !"shangshui.online".equalsIgnoreCase(uri.getHost())
                    || uri.getPort() != -1 && uri.getPort() != 443
                    || uri.getRawUserInfo() != null
                    || uri.getRawQuery() != null
                    || uri.getRawFragment() != null
                    || uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !"/".equals(uri.getRawPath())) {
                throw new IllegalArgumentException("微信支付通知域名无效");
            }
            return "https://shangshui.online";
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("微信支付通知域名无效");
        }
    }

    private static String requiredNoticeField(String value, int maxLength) {
        if (value == null || value.isBlank() || !value.equals(value.trim()) || value.length() > maxLength) {
            throw notificationRejected();
        }
        return value;
    }

    private static String required(String value) {
        if (value == null || value.isBlank() || !value.equals(value.trim())) {
            throw invalidChannelFacts();
        }
        return value;
    }

    /** 修复批次2：带字段名的校验（只暴露字段名与失败模式，不暴露值），定位候选真实凭据绑定问题。 */
    private static String required(String value, String field) {
        if (value == null || value.isBlank() || !value.equals(value.trim())) {
            throw new IllegalArgumentException("微信支付渠道事实无效: field=" + field
                    + ", blank=" + (value == null || value.isBlank())
                    + ", untrimmed=" + (value != null && !value.equals(value.trim()))
                    + ", len=" + (value == null ? -1 : value.length()));
        }
        return value;
    }

    /** 修复批次2：PEM 规范化——容忍 YAML 块标量尾换行，strip 后回写绑定值。 */
    private static String normalizePem(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("微信支付渠道事实无效: field=" + field + ", blank=true");
        }
        String stripped = value.strip();
        if (!stripped.startsWith("-----BEGIN")) {
            throw new IllegalArgumentException("微信支付渠道事实无效: field=" + field + ", not-pem");
        }
        return stripped;
    }

    private static String optional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (!value.equals(value.trim())) {
            throw invalidChannelFacts();
        }
        return value;
    }

    private static String stringField(Map<?, ?> object, String field) {
        Object value = object.get(field);
        if (!(value instanceof String string)) {
            throw invalidChannelFacts();
        }
        return required(string);
    }

    private static String optionalStringField(Map<?, ?> object, String field) {
        Object value = object.get(field);
        if (value == null) {
            return null;
        }
        if (!(value instanceof String string)) {
            throw invalidChannelFacts();
        }
        return optional(string);
    }

    private static long integerField(Map<?, ?> object, String field) {
        Object value = object.get(field);
        if (!(value instanceof Number number)) {
            throw invalidChannelFacts();
        }
        try {
            return new BigDecimal(number.toString()).longValueExact();
        } catch (NumberFormatException | ArithmeticException exception) {
            throw invalidChannelFacts();
        }
    }

    private static void requireCny(String currency) {
        if (!CNY.equals(currency)) {
            throw invalidChannelFacts();
        }
    }

    private static OffsetDateTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value);
        } catch (DateTimeParseException exception) {
            throw invalidChannelFacts();
        }
    }

    private void requireEnabled() {
        if (!properties.isEnabled()) {
            throw new IllegalStateException("微信支付V3未启用");
        }
    }

    private static IllegalArgumentException invalidChannelFacts() {
        return new IllegalArgumentException("微信支付渠道事实无效");
    }

    private static IllegalArgumentException notificationRejected() {
        return new IllegalArgumentException("微信支付通知验证失败");
    }

    private static SdkClients sdkClients(WechatV3Properties properties) {
        if (!properties.isEnabled()) {
            return new SdkClients(null, null, null);
        }
        try {
            validateProperties(properties);
            var privateKey = PemUtil.loadPrivateKeyFromString(properties.getPrivateKeyPem());
            var publicKey = PemUtil.loadPublicKeyFromString(properties.getPublicKeyPem());
            Config apiConfig = new RSAPublicKeyConfig.Builder()
                    .merchantId(properties.getMerchantId())
                    .merchantSerialNumber(properties.getMerchantSerialNumber())
                    .privateKey(privateKey)
                    .publicKey(publicKey)
                    .publicKeyId(properties.getPublicKeyId())
                    .apiV3Key(properties.getApiV3Key())
                    .build();
            NotificationConfig notificationConfig = new RSAPublicKeyNotificationConfig.Builder()
                    .publicKey(publicKey)
                    .publicKeyId(properties.getPublicKeyId())
                    .apiV3Key(properties.getApiV3Key())
                    .build();
            return new SdkClients(
                    new JsapiServiceExtension.Builder().config(apiConfig).build(),
                    new RefundService.Builder().config(apiConfig).build(),
                    new NotificationParser(notificationConfig));
        } catch (RuntimeException exception) {
            // 2026-11-15：吞 cause 导致候选真实凭据下无法定位失败点（修复批次2）；保留原消息语义，带上根因
            throw new IllegalStateException("微信支付V3配置无效", exception);
        }
    }

    private static void validateProperties(WechatV3Properties properties) {
        required(properties.getAppId(), "appId");
        required(properties.getMerchantId(), "merchantId");
        required(properties.getMerchantSerialNumber(), "merchantSerialNumber");
        // YAML 块标量(|)天然在值末尾保留换行——PEM 规范化 strip 后回写，供 SDK 构造使用（修复批次2）
        properties.setPrivateKeyPem(normalizePem(properties.getPrivateKeyPem(), "privateKeyPem"));
        required(properties.getApiV3Key(), "apiV3Key");
        required(properties.getPublicKeyId(), "publicKeyId");
        properties.setPublicKeyPem(normalizePem(properties.getPublicKeyPem(), "publicKeyPem"));
        normalizeNotifyBase(properties.getNotifyBaseUrl());
        if (!"wx834927bdc3a49fac".equals(properties.getAppId())
                || properties.getApiV3Key().getBytes(StandardCharsets.UTF_8).length != 32
                || !PUBLIC_KEY_ID.matcher(properties.getPublicKeyId()).matches()) {
            throw new IllegalArgumentException("微信支付V3配置无效");
        }
    }

    private record SdkClients(
            JsapiServiceExtension jsapiService,
            RefundService refundService,
            NotificationParser notificationParser) {
    }
}
