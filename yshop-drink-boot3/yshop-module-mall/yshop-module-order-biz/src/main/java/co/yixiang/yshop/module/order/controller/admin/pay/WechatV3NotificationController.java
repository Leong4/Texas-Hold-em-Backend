package co.yixiang.yshop.module.order.controller.admin.pay;

import co.yixiang.yshop.framework.tenant.core.aop.TenantIgnore;
import co.yixiang.yshop.module.order.service.storeorder.WechatV3OrderPaymentService;
import co.yixiang.yshop.module.order.service.storeorder.WechatV3OrderRefundService;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentFact;
import co.yixiang.yshop.module.pay.v3.api.WechatRefundFact;
import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import co.yixiang.yshop.module.pay.v3.api.WechatV3NotificationRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.annotation.*;

/** WeChat calls this only after the order service can synchronously commit a verified fact. */
@RestController
@RequiredArgsConstructor
@Slf4j
@RequestMapping("/pay/wechat/v3/notify")
public class WechatV3NotificationController {
    private final WechatV3Gateway gateway;
    private final WechatV3OrderPaymentService payments;
    private final WechatV3OrderRefundService refunds;
    private final co.yixiang.yshop.module.order.service.recharge.MemberRechargeService recharges;

    @ExceptionHandler({MissingRequestHeaderException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<Void> malformedNotification() {
        return ResponseEntity.badRequest().build();
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<Void> unsupportedNotificationContentType() {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).build();
    }

    @PostMapping("/payment")
    @PermitAll
    @TenantIgnore
    public ResponseEntity<Void> payment(
            @RequestBody String rawBody,
            @RequestHeader("Wechatpay-Timestamp") String timestamp,
            @RequestHeader("Wechatpay-Nonce") String nonce,
            @RequestHeader("Wechatpay-Serial") String serial,
            @RequestHeader("Wechatpay-Signature") String signature,
            @RequestHeader(value = "Wechatpay-Signature-Type", required = false) String signatureType,
            HttpServletRequest request) {
        if (!isJsonContentType(request.getContentType())) return unsupportedMediaType();
        final WechatPaymentFact fact;
        try {
            fact = gateway.parsePaymentNotification(new WechatV3NotificationRequest(
                    rawBody, timestamp, nonce, serial, signature, signatureType));
        } catch (RuntimeException invalidSignatureOrResource) {
            log.warn("Wechat V3 payment notification verification failed; category={}", invalidSignatureOrResource.getClass().getSimpleName());
            return ResponseEntity.badRequest().build();
        }
        try {
            if (fact.outTradeNo() != null && fact.outTradeNo().startsWith("RC")) {
                // #033 余额充值单：RC 前缀路由到充值入账（幂等）。
                recharges.applyPaymentFact(fact);
                return ResponseEntity.noContent().build();
            }
            payments.applyPaymentFact(fact);
            return ResponseEntity.noContent().build();
        } catch (RuntimeException processingFailure) {
            log.error("Wechat V3 payment notification was not committed; category={}", processingFailure.getClass().getSimpleName());
            return ResponseEntity.internalServerError().build();
        }
    }

    @PostMapping("/refund")
    @PermitAll
    @TenantIgnore
    public ResponseEntity<Void> refund(
            @RequestBody String rawBody,
            @RequestHeader("Wechatpay-Timestamp") String timestamp,
            @RequestHeader("Wechatpay-Nonce") String nonce,
            @RequestHeader("Wechatpay-Serial") String serial,
            @RequestHeader("Wechatpay-Signature") String signature,
            @RequestHeader(value = "Wechatpay-Signature-Type", required = false) String signatureType,
            HttpServletRequest request) {
        if (!isJsonContentType(request.getContentType())) return unsupportedMediaType();
        final WechatRefundFact fact;
        try {
            fact = gateway.parseRefundNotification(new WechatV3NotificationRequest(
                    rawBody, timestamp, nonce, serial, signature, signatureType));
        } catch (RuntimeException invalidSignatureOrResource) {
            log.warn("Wechat V3 refund notification verification failed; category={}", invalidSignatureOrResource.getClass().getSimpleName());
            return ResponseEntity.badRequest().build();
        }
        try {
            refunds.applyRefundFact(fact);
            return ResponseEntity.noContent().build();
        } catch (RuntimeException processingFailure) {
            log.error("Wechat V3 refund notification was not committed; category={}", processingFailure.getClass().getSimpleName());
            return ResponseEntity.internalServerError().build();
        }
    }

    private boolean isJsonContentType(String value) {
        if (value == null || value.isBlank()) return false;
        try { return MediaType.APPLICATION_JSON.isCompatibleWith(MediaType.parseMediaType(value)); }
        catch (IllegalArgumentException malformedType) { return false; }
    }

    private ResponseEntity<Void> unsupportedMediaType() {
        return ResponseEntity.status(HttpStatus.UNSUPPORTED_MEDIA_TYPE).build();
    }
}
