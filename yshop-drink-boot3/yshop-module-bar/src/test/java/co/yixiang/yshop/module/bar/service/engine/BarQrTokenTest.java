package co.yixiang.yshop.module.bar.service.engine;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 桌台二维码令牌单测：签名/校验/过期/防篡改。
 */
class BarQrTokenTest {

    private static final String SECRET = "unit-test-secret";
    private static final Instant NOW = Instant.parse("2026-10-12T12:00:00Z");

    @Test
    void signAndVerifyRoundtrip() {
        String token = BarQrToken.sign(SECRET, 3L, 600, NOW);
        assertEquals(3L, BarQrToken.verify(SECRET, token, NOW.plusSeconds(599)));
    }

    @Test
    void expiredTokenRejected() {
        String token = BarQrToken.sign(SECRET, 3L, 600, NOW);
        assertThrows(BarQrToken.ExpiredException.class,
                () -> BarQrToken.verify(SECRET, token, NOW.plusSeconds(601)));
    }

    @Test
    void tokenExpiresAtItsExpirySecond() {
        String token = BarQrToken.sign(SECRET, 3L, 600, NOW);
        assertThrows(BarQrToken.ExpiredException.class,
                () -> BarQrToken.verify(SECRET, token, NOW.plusSeconds(600)));
    }

    @Test
    void tamperedTableIdRejected() {
        String token = BarQrToken.sign(SECRET, 3L, 600, NOW);
        String tampered = token.replaceFirst("^T3\\.", "T4.");
        assertThrows(BarQrToken.InvalidException.class, () -> BarQrToken.verify(SECRET, tampered, NOW));
    }

    @Test
    void wrongSecretRejected() {
        String token = BarQrToken.sign(SECRET, 3L, 600, NOW);
        assertThrows(BarQrToken.InvalidException.class,
                () -> BarQrToken.verify("other-secret", token, NOW));
    }

    @Test
    void garbageRejected() {
        assertThrows(BarQrToken.InvalidException.class, () -> BarQrToken.verify(SECRET, "garbage", NOW));
        assertThrows(BarQrToken.InvalidException.class, () -> BarQrToken.verify(SECRET, "T3.abc.nosig", NOW));
    }
}
