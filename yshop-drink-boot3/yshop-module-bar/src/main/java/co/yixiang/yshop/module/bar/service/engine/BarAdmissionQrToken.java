package co.yixiang.yshop.module.bar.service.engine;

import co.yixiang.yshop.module.bar.dal.dataobject.BarSeatDO;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Long-lived table locator, domain-separated from expiring T tokens. Never a login or payment credential. */
public final class BarAdmissionQrToken {
    private BarAdmissionQrToken() {}

    public record Target(long shopId, long tableId, String tableCode, int seatNo) {}

    public static String sign(String secret, long shopId, long tableId, String tableCode, int seatNo) {
        if (secret == null || secret.isBlank() || shopId <= 0 || tableId <= 0
                || tableCode == null || !tableCode.matches("[A-Z0-9-]{1,16}")
                || seatNo < 0 || seatNo > BarSeatDO.MAX_SEAT_NO) {
            throw new BarQrToken.InvalidException();
        }
        String payload = "R1." + shopId + "." + tableId + "." + tableCode + "." + seatNo;
        return payload + "." + BarQrToken.hmac(secret, payload);
    }

    public static Target verify(String secret, String token) {
        if (secret == null || secret.isBlank() || token == null || token.length() > 256
                || !token.matches("R1\\.[1-9][0-9]{0,18}\\.[1-9][0-9]{0,18}\\.[A-Z0-9-]{1,16}\\.[0-9]\\.[a-f0-9]{64}")) {
            throw new BarQrToken.InvalidException();
        }
        int end = token.lastIndexOf('.');
        String payload = token.substring(0, end);
        if (!MessageDigest.isEqual(BarQrToken.hmac(secret, payload).getBytes(StandardCharsets.UTF_8),
                token.substring(end + 1).getBytes(StandardCharsets.UTF_8))) throw new BarQrToken.InvalidException();
        String[] parts = payload.split("\\.");
        try {
            int seatNo = Integer.parseInt(parts[4]);
            if (seatNo > BarSeatDO.MAX_SEAT_NO) throw new BarQrToken.InvalidException();
            return new Target(Long.parseLong(parts[1]), Long.parseLong(parts[2]), parts[3], seatNo);
        } catch (NumberFormatException e) {
            throw new BarQrToken.InvalidException();
        }
    }
}
