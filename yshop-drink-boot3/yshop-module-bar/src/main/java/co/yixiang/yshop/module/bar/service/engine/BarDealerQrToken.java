package co.yixiang.yshop.module.bar.service.engine;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 工作人员桌码（R2）：payload = "R2.{shopId}.{tableId}"，sig = HmacSHA256(payload, secret) hex。
 * 长期有效、只定位桌台（不携带座位号），与顾客 R1 码域分离，禁止混用；
 * 与 BarAdmissionQrToken 同纪律：仅桌面定位凭证，不是登录或支付凭证。
 */
public final class BarDealerQrToken {
    private BarDealerQrToken() {}

    public record Target(long shopId, long tableId) {}

    public static String sign(String secret, long shopId, long tableId) {
        if (secret == null || secret.isBlank() || shopId <= 0 || tableId <= 0) {
            throw new BarQrToken.InvalidException();
        }
        String payload = "R2." + shopId + "." + tableId;
        return payload + "." + BarQrToken.hmac(secret, payload);
    }

    public static Target verify(String secret, String token) {
        if (secret == null || secret.isBlank() || token == null || token.length() > 256
                || !token.matches("R2\\.[1-9][0-9]{0,18}\\.[1-9][0-9]{0,18}\\.[a-f0-9]{64}")) {
            throw new BarQrToken.InvalidException();
        }
        int end = token.lastIndexOf('.');
        String payload = token.substring(0, end);
        if (!MessageDigest.isEqual(BarQrToken.hmac(secret, payload).getBytes(StandardCharsets.UTF_8),
                token.substring(end + 1).getBytes(StandardCharsets.UTF_8))) throw new BarQrToken.InvalidException();
        String[] parts = payload.split("\\.");
        try {
            return new Target(Long.parseLong(parts[1]), Long.parseLong(parts[2]));
        } catch (NumberFormatException e) {
            throw new BarQrToken.InvalidException();
        }
    }
}
