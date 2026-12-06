package co.yixiang.yshop.module.member.dal.redis.order;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.spring.data.connection.RedissonConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Actual production Lua on a newly created, identity-checked loopback Redis; no business keys. */
@EnabledIfSystemProperty(named = "member.redis.audit.enabled", matches = "true")
class MiniRedisDAOAttemptIntegrationTest {
    private static final String APP = "synthetic-claim-audit";
    private static final Duration TTL = Duration.ofMinutes(10);
    private static RedissonConnectionFactory factory;
    private static RedissonClient client;
    private static StringRedisTemplate redis;
    private final MiniRedisDAO dao = new MiniRedisDAO();
    private String openid;
    private String suffix;
    private List<String> ownKeys;

    @BeforeAll
    static void verifyDisposableRedisBeforeAnyWrite() throws Exception {
        String expectedRunId = System.getProperty("member.redis.audit.expected-run-id", "");
        String expectedPid = System.getProperty("member.redis.audit.expected-pid", "");
        String expectedDir = System.getProperty("member.redis.audit.expected-dir", "");
        assertTrue(expectedRunId.matches("[a-f0-9]{40}"), "Explicit isolated run ID is required");
        assertTrue(expectedPid.matches("[1-9][0-9]*"), "Explicit isolated PID is required");
        assertTrue(!expectedDir.isBlank() && Path.of(expectedDir).isAbsolute(), "Explicit isolated dir is required");
        Config redisConfig = new Config();
        redisConfig.setThreads(2).setNettyThreads(2);
        redisConfig.useSingleServer().setAddress("redis://127.0.0.1:49379")
                .setConnectionMinimumIdleSize(1).setConnectionPoolSize(2)
                .setSubscriptionConnectionMinimumIdleSize(1).setSubscriptionConnectionPoolSize(1)
                .setConnectTimeout(3000).setTimeout(3000).setRetryAttempts(0);
        client = Redisson.create(redisConfig);
        factory = new RedissonConnectionFactory(client);
        factory.afterPropertiesSet();
        try (var connection = factory.getConnection()) {
            Properties server = connection.serverCommands().info("server");
            assertNotNull(server);
            assertEquals("49379", server.getProperty("tcp_port"), "Wrong isolated port");
            assertEquals(expectedRunId, server.getProperty("run_id"), "Wrong isolated run ID");
            assertEquals(expectedPid, server.getProperty("process_id"), "Wrong isolated PID");
            Properties config = connection.serverCommands().getConfig("dir");
            assertNotNull(config);
            assertEquals(Path.of(expectedDir).toRealPath(), Path.of(config.getProperty("dir")).toRealPath(),
                    "Wrong isolated data directory");
            // All calls above are read-only. No writes or deletion on a mismatched instance.
            redis = new StringRedisTemplate(factory);
        } catch (Exception | Error failure) {
            try {
                factory.destroy();
            } finally {
                client.shutdown();
                factory = null;
            }
            throw failure;
        }
    }

    @AfterAll
    static void closeClient() throws Exception {
        try {
            if (factory != null) factory.destroy();
        } finally {
            if (client != null) client.shutdown();
        }
    }

    @BeforeEach
    void uniqueSyntheticNamespace() throws Exception {
        assertNotNull(redis);
        openid = "synthetic-" + UUID.randomUUID();
        suffix = APP + ":" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(openid.getBytes(StandardCharsets.UTF_8)));
        ownKeys = List.of(ownerKey(), attemptKey(), proofKey(91L), proofKey(92L));
        assertTrue(ownKeys.stream().noneMatch(key -> Boolean.TRUE.equals(redis.hasKey(key))));
        ReflectionTestUtils.setField(dao, "stringRedisTemplate", redis);
    }

    @AfterEach
    void removeOnlyOwnSyntheticKeys() {
        if (ownKeys != null) redis.delete(ownKeys);
    }

    @Test
    void rollbackAllowsNewUserIdToRetryImmediately() {
        String first = reserve(91L);
        assertTrue(dao.bindVerifiedOpenIdAttempt(APP, 91L, openid, first, TTL));
        assertTrue(dao.releaseVerifiedOpenIdAttempt(APP, 91L, openid, first));
        assertFalse(dao.hasVerifiedOpenId(APP, 91L, openid));
        assertFalse(Boolean.TRUE.equals(redis.hasKey(ownerKey())));
        String retry = reserve(92L);
        assertTrue(dao.bindVerifiedOpenIdAttempt(APP, 92L, openid, retry, TTL));
        assertTrue(dao.completeVerifiedOpenIdAttempt(APP, 92L, openid, retry));
        assertTrue(dao.hasVerifiedOpenId(APP, 92L, openid));
        assertFalse(dao.releaseVerifiedOpenIdAttempt(APP, 91L, openid, first));
        assertTrue(dao.hasVerifiedOpenId(APP, 92L, openid));
    }

    @Test
    void committedIdentityUsesCanonicalFormatAndCannotBeReleasedByOldAttempt() {
        String nonce = reserve(91L);
        assertTrue(dao.bindVerifiedOpenIdAttempt(APP, 91L, openid, nonce, TTL));
        assertTrue(dao.completeVerifiedOpenIdAttempt(APP, 91L, openid, nonce));
        assertEquals("91", redis.opsForValue().get(ownerKey()));
        assertEquals("1", redis.opsForValue().get(proofKey(91L)));
        assertFalse(Boolean.TRUE.equals(redis.hasKey(attemptKey())));
        assertTrue(redis.getExpire(ownerKey()) > 0);
        assertTrue(redis.getExpire(proofKey(91L)) > 0);
        assertFalse(dao.releaseVerifiedOpenIdAttempt(APP, 91L, openid, nonce));
        assertNull(dao.reserveVerifiedOpenIdAttempt(APP, 92L, openid, TTL));
        assertTrue(dao.hasVerifiedOpenId(APP, 91L, openid));
    }

    @Test
    void failurePreservesPreexistingProof() {
        assertTrue(dao.bindVerifiedOpenId(APP, 91L, openid, TTL));
        String nonce = reserve(91L);
        assertTrue(dao.bindVerifiedOpenIdAttempt(APP, 91L, openid, nonce, TTL));
        assertTrue(dao.releaseVerifiedOpenIdAttempt(APP, 91L, openid, nonce));
        assertTrue(dao.hasVerifiedOpenId(APP, 91L, openid));
        assertEquals("1", redis.opsForValue().get(proofKey(91L)));
        assertNull(dao.reserveVerifiedOpenIdAttempt(APP, 92L, openid, TTL));
    }

    @Test
    void failureCannotEraseSuccessfulConcurrentLegacyProof() {
        String nonce = reserve(91L);
        assertTrue(dao.bindVerifiedOpenIdAttempt(APP, 91L, openid, nonce, TTL));
        assertTrue(dao.bindVerifiedOpenId(APP, 91L, openid, TTL));
        assertTrue(dao.releaseVerifiedOpenIdAttempt(APP, 91L, openid, nonce));
        assertTrue(dao.hasVerifiedOpenId(APP, 91L, openid));
        assertNull(dao.reserveVerifiedOpenIdAttempt(APP, 92L, openid, TTL));
        assertTrue(dao.hasVerifiedOpenId(APP, 91L, openid));
    }

    @Test
    void wrongNonceCannotBindCompleteOrDeleteActiveReservation() {
        String nonce = reserve(91L);
        assertFalse(dao.bindVerifiedOpenIdAttempt(APP, 91L, openid, "wrong-attempt", TTL));
        assertFalse(dao.completeVerifiedOpenIdAttempt(APP, 91L, openid, "wrong-attempt"));
        assertFalse(dao.releaseVerifiedOpenIdAttempt(APP, 91L, openid, "wrong-attempt"));
        assertEquals(nonce, redis.opsForValue().get(attemptKey()));
        assertNull(dao.reserveVerifiedOpenIdAttempt(APP, 92L, openid, TTL));
        assertTrue(dao.bindVerifiedOpenIdAttempt(APP, 91L, openid, nonce, TTL));
        assertTrue(dao.completeVerifiedOpenIdAttempt(APP, 91L, openid, nonce));
    }

    @Test
    void competingRequestsHaveExactlyOneActiveReservation() throws Exception {
        var executor = Executors.newFixedThreadPool(8);
        var ready = new CountDownLatch(8);
        var start = new CountDownLatch(1);
        var tasks = new ArrayList<java.util.concurrent.Future<String>>();
        try {
            for (int i = 0; i < 8; i++) {
                long uid = i % 2 == 0 ? 91L : 92L;
                tasks.add(executor.submit(() -> {
                    ready.countDown();
                    assertTrue(start.await(5, TimeUnit.SECONDS));
                    return dao.reserveVerifiedOpenIdAttempt(APP, uid, openid, TTL);
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            int winners = 0;
            for (var task : tasks) if (task.get(10, TimeUnit.SECONDS) != null) winners++;
            assertEquals(1, winners);
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertTrue(executor.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    private String reserve(Long uid) {
        String nonce = dao.reserveVerifiedOpenIdAttempt(APP, uid, openid, TTL);
        assertNotNull(nonce, "Synthetic attempt must be reserved");
        return nonce;
    }

    private String ownerKey() { return "yshop_mini_login_openid_owner:" + suffix; }
    private String attemptKey() { return "yshop_mini_login_openid_attempt:" + suffix; }
    private String proofKey(Long uid) {
        return "yshop_mini_login_openid_proof:" + APP + ":" + uid + ":" + suffix.substring(APP.length() + 1);
    }
}
