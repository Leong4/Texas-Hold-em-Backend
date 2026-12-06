package co.yixiang.yshop.module.member.dal.redis.order;

import co.yixiang.yshop.framework.common.util.json.JsonUtils;
import jakarta.annotation.Resource;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Repository;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;


import static co.yixiang.yshop.module.member.dal.redis.RedisKeyConstants.YSHOP_MINI_LOGIN_CACHE_KEY;


/**
 *
 * @author yshop
 */
@Repository
public class MiniRedisDAO {

    private static final String VERIFIED_SESSION_PREFIX = "yshop_mini_login_verified_session:";
    private static final String OPENID_OWNER_PREFIX = "yshop_mini_login_openid_owner:";
    private static final String OPENID_PROOF_PREFIX = "yshop_mini_login_openid_proof:";
    private static final String OPENID_ATTEMPT_PREFIX = "yshop_mini_login_openid_attempt:";
    private static final RedisScript<Long> CLAIM_OPENID_OWNER = new DefaultRedisScript<>("""
            local owner = redis.call('GET', KEYS[1])
            local ownerId = owner
            if owner then
              local separator = string.find(owner, '|', 1, true)
              if separator then ownerId = string.sub(owner, 1, separator - 1) end
            end
            if (not owner) then
              redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
              return 1
            end
            if ownerId == ARGV[1] then
              redis.call('EXPIRE', KEYS[1], ARGV[2])
              return 1
            end
            return 0
            """, Long.class);
    private static final RedisScript<Long> BIND_VERIFIED_OPENID = new DefaultRedisScript<>("""
            local owner = redis.call('GET', KEYS[1])
            local ownerId = owner
            if owner then
              local separator = string.find(owner, '|', 1, true)
              if separator then ownerId = string.sub(owner, 1, separator - 1) end
              if ownerId ~= ARGV[1] then return 0 end
            end
            redis.call('SET', KEYS[1], ARGV[1], 'EX', ARGV[2])
            redis.call('SET', KEYS[2], '1', 'EX', ARGV[2])
            return 1
            """, Long.class);
    private static final RedisScript<Long> RESERVE_OPENID_ATTEMPT = new DefaultRedisScript<>("""
            local owner = redis.call('GET', KEYS[1])
            local activeAttempt = redis.call('GET', KEYS[2])
            if activeAttempt then return 0 end

            local ownerId = nil
            local ownerAttempt = nil
            if owner then
              local separator = string.find(owner, '|', 1, true)
              if separator then
                ownerId = string.sub(owner, 1, separator - 1)
                ownerAttempt = string.sub(owner, separator + 1)
              else
                ownerId = owner
              end
            end
            if owner and ownerAttempt then
              -- The application checks the database owner before calling this script.
              -- With no active attempt, a nonce owner is an expired/rolled-back lease.
              local staleProofKey = ARGV[4] .. ownerId .. ':' .. ARGV[5]
              redis.call('DEL', staleProofKey)
              redis.call('DEL', KEYS[1])
              owner = false
            elseif owner and ownerId ~= ARGV[1] then
              -- Legacy UID-only owners are retained for the existing auth2 flow.
              return 0
            end

            redis.call('SET', KEYS[2], ARGV[2], 'EX', ARGV[3])
            if not owner then
              redis.call('SET', KEYS[1], ARGV[1] .. '|' .. ARGV[2], 'EX', ARGV[3])
            end
            return 1
            """, Long.class);
    private static final RedisScript<Long> BIND_OPENID_ATTEMPT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) ~= ARGV[2] then return 0 end
            local owner = redis.call('GET', KEYS[1])
            if not owner then return 0 end
            local separator = string.find(owner, '|', 1, true)
            local ownerId = separator and string.sub(owner, 1, separator - 1) or owner
            if ownerId ~= ARGV[1] then return 0 end
            local proof = redis.call('GET', KEYS[3])
            if proof and proof ~= '1' and string.sub(proof, 1, 2) ~= '1|' then return 0 end
            if not proof then
              redis.call('SET', KEYS[3], '1|' .. ARGV[2], 'EX', ARGV[3])
            else
              redis.call('EXPIRE', KEYS[3], ARGV[3])
            end
            redis.call('EXPIRE', KEYS[1], ARGV[3])
            return 1
            """, Long.class);
    private static final RedisScript<Long> COMPLETE_OPENID_ATTEMPT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) ~= ARGV[2] then return 0 end
            local owner = redis.call('GET', KEYS[1])
            if not owner then return 0 end
            local separator = string.find(owner, '|', 1, true)
            local ownerId = separator and string.sub(owner, 1, separator - 1) or owner
            if ownerId ~= ARGV[1] then return 0 end
            local proof = redis.call('GET', KEYS[3])
            if not proof or (proof ~= '1' and string.sub(proof, 1, 2) ~= '1|') then return 0 end
            local normalizeOwner = owner == ARGV[1] .. '|' .. ARGV[2]
            local normalizeProof = proof == '1|' .. ARGV[2]
            local ownerTtl = normalizeOwner and redis.call('TTL', KEYS[1]) or nil
            local proofTtl = normalizeProof and redis.call('TTL', KEYS[3]) or nil
            if (ownerTtl == 0 or ownerTtl == -2) or (proofTtl == 0 or proofTtl == -2) then return 0 end
            if normalizeOwner then
              if ownerTtl > 0 then
                redis.call('SET', KEYS[1], ARGV[1], 'EX', ownerTtl)
              else
                redis.call('SET', KEYS[1], ARGV[1])
              end
            end
            if normalizeProof then
              if proofTtl > 0 then
                redis.call('SET', KEYS[3], '1', 'EX', proofTtl)
              else
                redis.call('SET', KEYS[3], '1')
              end
            end
            redis.call('DEL', KEYS[2])
            return 1
            """, Long.class);
    private static final RedisScript<Long> RELEASE_OPENID_ATTEMPT = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[2]) ~= ARGV[2] then return 0 end
            local proof = redis.call('GET', KEYS[3])
            if proof == '1|' .. ARGV[2] then
              redis.call('DEL', KEYS[3])
            end
            local owner = redis.call('GET', KEYS[1])
            if owner == ARGV[1] .. '|' .. ARGV[2] and not redis.call('GET', KEYS[3]) then
              redis.call('DEL', KEYS[1])
            end
            redis.call('DEL', KEYS[2])
            return 1
            """, Long.class);

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    public String get(String key) {
        String redisKey = formatKey(key);
        return stringRedisTemplate.opsForValue().get(redisKey);
    }

    public String set(String str,String key) {
        String redisKey = formatKey(key);
        stringRedisTemplate.opsForValue().set(redisKey, str);
        return key;
    }

    public void delete(String key) {
        String redisKey = formatKey(key);
        stringRedisTemplate.delete(redisKey);
    }

    /** Stores a code2session session key under the formal AppID and hashed openid. */
    public void saveVerifiedSessionKey(String appId, String openid, String sessionKey, Duration ttl) {
        requireBinding(appId, openid);
        if (sessionKey == null || sessionKey.isBlank()) throw new IllegalArgumentException("session is required");
        long ttlSeconds = ttlSeconds(ttl);
        stringRedisTemplate.opsForValue().set(sessionKey(appId, openid), sessionKey, Duration.ofSeconds(ttlSeconds));
    }

    /** Reads only the session created by code2session for this AppID/openid pair. */
    public String getVerifiedSessionKey(String appId, String openid) {
        requireBinding(appId, openid);
        return stringRedisTemplate.opsForValue().get(sessionKey(appId, openid));
    }

    public void deleteVerifiedSessionKey(String appId, String openid) {
        requireBinding(appId, openid);
        stringRedisTemplate.delete(sessionKey(appId, openid));
    }

    /**
     * Reserves an AppID/openid binding for one member while the phone login is
     * being completed. The Redis script makes the owner check and reservation
     * atomic, so two members cannot claim the same mini-program openid.
     */
    public boolean reserveVerifiedOpenId(String appId, Long memberId, String openid, Duration ttl) {
        return claimOwner(appId, memberId, openid, ttl);
    }

    /** Reserves an unbound identity for one transaction and returns its opaque attempt nonce. */
    public String reserveVerifiedOpenIdAttempt(String appId, Long memberId, String openid, Duration ttl) {
        requireBinding(appId, openid);
        if (memberId == null || memberId <= 0) return null;
        long ttlSeconds = ttlSeconds(ttl);
        String attemptId = UUID.randomUUID().toString();
        String openidHash = hash(openid);
        try {
            Long reserved = stringRedisTemplate.execute(RESERVE_OPENID_ATTEMPT,
                    List.of(ownerKey(appId, openid), attemptKey(appId, openid), proofKey(appId, memberId, openid)),
                    memberId.toString(), attemptId, Long.toString(ttlSeconds),
                    OPENID_PROOF_PREFIX + appId + ":", openidHash);
            return Long.valueOf(1L).equals(reserved) ? attemptId : null;
        } catch (RuntimeException failure) {
            RuntimeException cleanupFailure = null;
            for (int retry = 0; retry < 2; retry++) {
                try {
                    releaseVerifiedOpenIdAttempt(appId, memberId, openid, attemptId);
                    cleanupFailure = null;
                    break;
                } catch (RuntimeException retryFailure) {
                    cleanupFailure = retryFailure;
                }
            }
            if (cleanupFailure != null) failure.addSuppressed(cleanupFailure);
            throw failure;
        }
    }

    /** Persists the AppID/member/openid provenance after token issuance. */
    public boolean bindVerifiedOpenId(String appId, Long memberId, String openid, Duration ttl) {
        requireBinding(appId, openid);
        if (memberId == null || memberId <= 0) return false;
        long ttlSeconds = ttlSeconds(ttl);
        Long bound = stringRedisTemplate.execute(BIND_VERIFIED_OPENID,
                List.of(ownerKey(appId, openid), proofKey(appId, memberId, openid)),
                memberId.toString(), Long.toString(ttlSeconds));
        return Long.valueOf(1L).equals(bound);
    }

    /** Writes a proof owned by this attempt; an existing proof is preserved. */
    public boolean bindVerifiedOpenIdAttempt(String appId, Long memberId, String openid,
                                             String attemptId, Duration ttl) {
        requireAttempt(appId, memberId, openid, attemptId);
        long ttlSeconds = ttlSeconds(ttl);
        Long bound = stringRedisTemplate.execute(BIND_OPENID_ATTEMPT,
                List.of(ownerKey(appId, openid), attemptKey(appId, openid), proofKey(appId, memberId, openid)),
                memberId.toString(), attemptId, Long.toString(ttlSeconds));
        return Long.valueOf(1L).equals(bound);
    }

    /** Clears only the temporary marker after the database transaction commits. */
    public boolean completeVerifiedOpenIdAttempt(String appId, Long memberId, String openid, String attemptId) {
        requireAttempt(appId, memberId, openid, attemptId);
        Long completed = stringRedisTemplate.execute(COMPLETE_OPENID_ATTEMPT,
                List.of(ownerKey(appId, openid), attemptKey(appId, openid), proofKey(appId, memberId, openid)),
                memberId.toString(), attemptId);
        return Long.valueOf(1L).equals(completed);
    }

    /** CAS rollback; preserves a pre-existing UID reservation or any non-attempt proof. */
    public boolean releaseVerifiedOpenIdAttempt(String appId, Long memberId, String openid, String attemptId) {
        requireAttempt(appId, memberId, openid, attemptId);
        Long released = stringRedisTemplate.execute(RELEASE_OPENID_ATTEMPT,
                List.of(ownerKey(appId, openid), attemptKey(appId, openid), proofKey(appId, memberId, openid)),
                memberId.toString(), attemptId);
        return Long.valueOf(1L).equals(released);
    }

    /**
     * 2026-11-19 #032：手机号即账户（B 语义）——DB 侧 openid 凭证转移后，同步释放 Redis 侧
     * 旧账户的归属记录（ownerKey/attemptKey/proofKey），否则新账户 reserve 必撞 owner 归属冲突。
     * ownerKey 仅在仍归该会员时删除（防误清并发新认领）；proof 按 (memberId, openid) 精确删。
     */
    public void releaseOpenIdOwnership(String appId, Long memberId, String openid) {
        requireBinding(appId, openid);
        if (memberId == null || memberId <= 0) return;
        String owner = stringRedisTemplate.opsForValue().get(ownerKey(appId, openid));
        if (Objects.equals(ownerId(owner), memberId.toString())) {
            stringRedisTemplate.delete(ownerKey(appId, openid));
        }
        stringRedisTemplate.delete(attemptKey(appId, openid));
        stringRedisTemplate.delete(proofKey(appId, memberId, openid));
    }

    /** Returns true only while both the single-owner record and user proof exist. */
    public boolean hasVerifiedOpenId(String appId, Long memberId, String openid) {
        requireBinding(appId, openid);
        if (memberId == null || memberId <= 0) return false;
        String owner = stringRedisTemplate.opsForValue().get(ownerKey(appId, openid));
        if (!Objects.equals(ownerId(owner), memberId.toString())) return false;
        String proof = stringRedisTemplate.opsForValue().get(proofKey(appId, memberId, openid));
        return "1".equals(proof) || (proof != null && proof.startsWith("1|"));
    }

    private boolean claimOwner(String appId, Long memberId, String openid, Duration ttl) {
        requireBinding(appId, openid);
        if (memberId == null || memberId <= 0) return false;
        long ttlSeconds = ttlSeconds(ttl);
        Long claimed = stringRedisTemplate.execute(CLAIM_OPENID_OWNER, List.of(ownerKey(appId, openid)),
                memberId.toString(), Long.toString(ttlSeconds));
        return Long.valueOf(1L).equals(claimed);
    }

    private static void requireAttempt(String appId, Long memberId, String openid, String attemptId) {
        requireBinding(appId, openid);
        if (memberId == null || memberId <= 0 || attemptId == null || attemptId.isBlank()) {
            throw new IllegalArgumentException("verified mini program attempt is required");
        }
    }

    private static String ownerId(String owner) {
        if (owner == null) return null;
        int separator = owner.indexOf('|');
        return separator < 0 ? owner : owner.substring(0, separator);
    }

    private static long ttlSeconds(Duration ttl) {
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("positive TTL is required");
        }
        long seconds = ttl.toSeconds();
        if (seconds <= 0) throw new IllegalArgumentException("positive TTL is required");
        return seconds;
    }

    private static void requireBinding(String appId, String openid) {
        if (appId == null || appId.isBlank() || openid == null || openid.isBlank()) {
            throw new IllegalArgumentException("verified mini program identity is required");
        }
    }

    private static String sessionKey(String appId, String openid) {
        return VERIFIED_SESSION_PREFIX + appId + ":" + hash(openid);
    }

    private static String ownerKey(String appId, String openid) {
        return OPENID_OWNER_PREFIX + appId + ":" + hash(openid);
    }

    private static String attemptKey(String appId, String openid) {
        return OPENID_ATTEMPT_PREFIX + appId + ":" + hash(openid);
    }

    private static String proofKey(String appId, Long memberId, String openid) {
        return OPENID_PROOF_PREFIX + appId + ":" + memberId + ":" + hash(openid);
    }

    private static String hash(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }



    private static String formatKey(String key) {
        return String.format(YSHOP_MINI_LOGIN_CACHE_KEY.getKeyTemplate(), key);
    }

}
