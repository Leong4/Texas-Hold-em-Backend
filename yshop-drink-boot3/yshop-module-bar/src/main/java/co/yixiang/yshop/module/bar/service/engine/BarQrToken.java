package co.yixiang.yshop.module.bar.service.engine;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;

/**
 * 桌台二维码令牌：payload = "T{tableId}.{expEpochSeconds}"，
 * sig = HmacSHA256(payload, secret) 的 hex。扫码上桌的唯一凭证。
 */
public final class BarQrToken {

    private BarQrToken() {
    }

    public record Token(long tableId, long expireAt, String token) {
    }

    public static String sign(String secret, long tableId, long ttlSeconds, Instant now) {
        long exp = now.getEpochSecond() + ttlSeconds;
        String payload = "T" + tableId + "." + exp;
        return payload + "." + hmac(secret, payload);
    }

    /**
     * 校验并解出桌号；过期抛 {@link ExpiredException}，签名/格式错误抛 {@link InvalidException}
     */
    public static long verify(String secret, String token, Instant now) {
        int lastDot = token.lastIndexOf('.');
        if (lastDot <= 0) {
            throw new InvalidException();
        }
        String payload = token.substring(0, lastDot);
        String sig = token.substring(lastDot + 1);
        if (!MessageDigest.isEqual(hmac(secret, payload).getBytes(StandardCharsets.UTF_8),
                sig.getBytes(StandardCharsets.UTF_8))) {
            throw new InvalidException();
        }
        if (!payload.startsWith("T")) {
            throw new InvalidException();
        }
        String[] parts = payload.substring(1).split("\\.");
        if (parts.length != 2) {
            throw new InvalidException();
        }
        long tableId;
        long exp;
        try {
            tableId = Long.parseLong(parts[0]);
            exp = Long.parseLong(parts[1]);
        } catch (NumberFormatException e) {
            throw new InvalidException();
        }
        if (now.getEpochSecond() >= exp) {
            throw new ExpiredException();
        }
        return tableId;
    }

    static String hmac(String secret, String payload) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] out = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(out.length * 2);
            for (byte b : out) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("HmacSHA256 unavailable", e);
        }
    }

    public static class InvalidException extends RuntimeException {
        public InvalidException() {
            super("qr token invalid");
        }
    }

    public static class ExpiredException extends RuntimeException {
        public ExpiredException() {
            super("qr token expired");
        }
    }
}
