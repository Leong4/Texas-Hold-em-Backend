package co.yixiang.yshop.module.member.dal.redis.order;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MiniRedisDAOTest {

    private static final String APP_ID = "wx834927bdc3a49fac";
    private static final String OPENID = "unit-test-openid";
    private static final Duration TTL = Duration.ofMinutes(10);

    private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
    @SuppressWarnings("unchecked")
    private final ValueOperations<String, String> values = mock(ValueOperations.class);
    private final MiniRedisDAO dao = new MiniRedisDAO();

    @BeforeEach
    void injectRedis() {
        when(redis.opsForValue()).thenReturn(values);
        ReflectionTestUtils.setField(dao, "stringRedisTemplate", redis);
    }

    @Test
    void sessionAndProofKeysHashOpenIdAndCarryTtl() {
        dao.saveVerifiedSessionKey(APP_ID, OPENID, "session-key-fixture", TTL);

        org.mockito.ArgumentCaptor<String> key = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(values).set(key.capture(), eq("session-key-fixture"), eq(TTL));
        assertTrue(key.getValue().startsWith("yshop_mini_login_verified_session:" + APP_ID + ":"));
        assertFalse(key.getValue().contains(OPENID));

        when(redis.execute(any(), anyList(), any(), any())).thenReturn(1L);
        assertTrue(dao.bindVerifiedOpenId(APP_ID, 91L, OPENID, TTL));
        org.mockito.ArgumentCaptor<RedisScript> bindingScript =
                org.mockito.ArgumentCaptor.forClass(RedisScript.class);
        org.mockito.ArgumentCaptor<List<String>> bindingKeys =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(redis).execute(bindingScript.capture(), bindingKeys.capture(), eq("91"), eq("600"));
        assertEquals(2, bindingKeys.getValue().size());
        assertTrue(bindingKeys.getValue().stream().noneMatch(redisKey -> redisKey.contains(OPENID)));
        assertTrue(bindingScript.getValue().getScriptAsString().contains("redis.call('SET', KEYS[1], ARGV[1]"));
        assertTrue(bindingScript.getValue().getScriptAsString().contains("redis.call('SET', KEYS[2], '1'"));
    }

    @Test
    void expiredOrOtherOwnersCannotProvePaymentIdentity() {
        when(values.get(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0, String.class);
            if (key.startsWith("yshop_mini_login_openid_owner:")) return "91";
            if (key.startsWith("yshop_mini_login_openid_proof:")) return "1";
            return null;
        });
        assertTrue(dao.hasVerifiedOpenId(APP_ID, 91L, OPENID));

        when(values.get(anyString())).thenReturn(null);
        assertFalse(dao.hasVerifiedOpenId(APP_ID, 91L, OPENID));

        when(redis.execute(any(), anyList(), any(), any())).thenReturn(0L);
        assertFalse(dao.reserveVerifiedOpenId(APP_ID, 92L, OPENID, TTL));
        verify(redis, never()).delete(anyString());
    }

    @Test
    void attemptReservationUsesOpaqueNonceAndHashedKeys() {
        when(redis.execute(any(), anyList(), any(), any(), any(), any(), any())).thenReturn(1L);

        String attempt = dao.reserveVerifiedOpenIdAttempt(APP_ID, 91L, OPENID, TTL);

        assertNotNull(attempt);
        assertNotEquals(OPENID, attempt);
        org.mockito.ArgumentCaptor<RedisScript> script = org.mockito.ArgumentCaptor.forClass(RedisScript.class);
        org.mockito.ArgumentCaptor<List<String>> keys = org.mockito.ArgumentCaptor.forClass(List.class);
        org.mockito.ArgumentCaptor<String> nonce = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(redis).execute(script.capture(), keys.capture(), eq("91"), nonce.capture(), eq("600"),
                anyString(), anyString());
        assertEquals(attempt, nonce.getValue());
        assertTrue(keys.getValue().stream().allMatch(key -> !key.contains(OPENID)));
        assertTrue(keys.getValue().stream().anyMatch(key -> key.startsWith("yshop_mini_login_openid_attempt:")));
        assertTrue(script.getValue().getScriptAsString().contains("activeAttempt"));
    }

    @Test
    void rollbackScriptDeletesOnlyProofAndOwnerCreatedByTheSameNonce() {
        when(redis.execute(any(), anyList(), any(), any())).thenReturn(1L);

        assertTrue(dao.releaseVerifiedOpenIdAttempt(APP_ID, 91L, OPENID, "attempt-nonce-fixture"));

        org.mockito.ArgumentCaptor<RedisScript> script = org.mockito.ArgumentCaptor.forClass(RedisScript.class);
        org.mockito.ArgumentCaptor<List<String>> keys = org.mockito.ArgumentCaptor.forClass(List.class);
        verify(redis).execute(script.capture(), keys.capture(), eq("91"), eq("attempt-nonce-fixture"));
        String lua = script.getValue().getScriptAsString();
        assertTrue(lua.contains("GET', KEYS[2]) ~= ARGV[2]"));
        assertTrue(lua.contains("proof == '1|' .. ARGV[2]"));
        assertTrue(lua.contains("owner == ARGV[1] .. '|' .. ARGV[2]"));
        assertTrue(keys.getValue().stream().allMatch(key -> !key.contains(OPENID)));
    }

    @Test
    void reservationFailureRetriesNonceCleanupAndKeepsThePrimaryFailure() {
        RuntimeException reservationFailure = new IllegalStateException("synthetic-reservation-failure-marker");
        RuntimeException firstCleanupFailure = new IllegalStateException("synthetic-cleanup-failure-marker");
        when(redis.execute(any(RedisScript.class), anyList(), any(), any(), any(), any(), any()))
                .thenThrow(reservationFailure);
        when(redis.execute(any(RedisScript.class), anyList(), any(), any()))
                .thenThrow(firstCleanupFailure)
                .thenReturn(1L);

        RuntimeException failure = org.junit.jupiter.api.Assertions.assertThrows(RuntimeException.class,
                () -> dao.reserveVerifiedOpenIdAttempt(APP_ID, 91L, OPENID, TTL));

        org.junit.jupiter.api.Assertions.assertSame(reservationFailure, failure);
        assertEquals(0, failure.getSuppressed().length);
        verify(redis, org.mockito.Mockito.times(2))
                .execute(any(RedisScript.class), anyList(), any(), any());
    }

    @Test
    void existingAndAttemptProofFormatsRemainReadable() {
        when(values.get(anyString())).thenAnswer(invocation -> {
            String key = invocation.getArgument(0, String.class);
            if (key.startsWith("yshop_mini_login_openid_owner:")) return "91|attempt-nonce-fixture";
            if (key.startsWith("yshop_mini_login_openid_proof:")) return "1|attempt-nonce-fixture";
            return null;
        });

        assertTrue(dao.hasVerifiedOpenId(APP_ID, 91L, OPENID));
    }
}
