package co.yixiang.yshop.module.system.service.oauth2;

import co.yixiang.yshop.framework.common.exception.ServiceException;
import co.yixiang.yshop.module.system.dal.dataobject.oauth2.OAuth2AccessTokenDO;
import co.yixiang.yshop.module.system.dal.mysql.oauth2.OAuth2AccessTokenMapper;
import co.yixiang.yshop.module.system.dal.mysql.oauth2.OAuth2RefreshTokenMapper;
import co.yixiang.yshop.module.system.dal.redis.oauth2.OAuth2AccessTokenRedisDAO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Regression for cache invalidation when the database row no longer exists.
 * Synthetic state only: production service, mock mappers, isolated in-memory cache.
 */
class OAuth2TokenCacheRollbackTest {

    private OAuth2AccessTokenMapper accessTokenMapper;
    private OAuth2RefreshTokenMapper refreshTokenMapper;
    private InMemoryAccessTokenRedisDAO redisDAO;
    private OAuth2TokenServiceImpl service;

    @BeforeEach
    void setUp() throws ReflectiveOperationException {
        accessTokenMapper = mock(OAuth2AccessTokenMapper.class);
        refreshTokenMapper = mock(OAuth2RefreshTokenMapper.class);
        redisDAO = new InMemoryAccessTokenRedisDAO();
        service = new OAuth2TokenServiceImpl();
        inject(service, "oauth2AccessTokenMapper", accessTokenMapper);
        inject(service, "oauth2RefreshTokenMapper", refreshTokenMapper);
        inject(service, "oauth2AccessTokenRedisDAO", redisDAO);
    }

    @Test
    void removeAfterDatabaseRollbackMustInvalidateRemainingCacheEntry() {
        String token = "synthetic-rolled-back-token";
        OAuth2AccessTokenDO cached = token(token);
        redisDAO.put(cached);
        when(accessTokenMapper.selectByAccessToken(token)).thenReturn(null);
        assertSame(cached, service.checkAccessToken(token));

        assertNull(service.removeAccessToken(token));

        // The database row is already gone after transaction rollback, but its cache entry
        // still exists. Removal must invalidate that cache entry even when the DB lookup misses.
        assertThrows(ServiceException.class, () -> service.checkAccessToken(token));
        assertNull(redisDAO.peek(token));
        assertEquals(1, redisDAO.deleteCount(token));
    }

    @Test
    void databaseBackedRemovalStillDeletesDatabaseRefreshTokenAndCache() {
        String token = "synthetic-db-backed-token";
        String refreshToken = "synthetic-refresh-token";
        OAuth2AccessTokenDO stored = token(token).setRefreshToken(refreshToken);
        redisDAO.put(stored);
        when(accessTokenMapper.selectByAccessToken(token)).thenReturn(stored);

        OAuth2AccessTokenDO removed = service.removeAccessToken(token);

        assertSame(stored, removed);
        verify(accessTokenMapper).deleteById(stored.getId());
        verify(refreshTokenMapper).deleteByRefreshToken(refreshToken);
        assertNull(redisDAO.peek(token));
        assertEquals(1, redisDAO.deleteCount(token));
    }

    @Test
    void unknownTokenRemovalRemainsIdempotent() {
        String token = "synthetic-unknown-token";
        when(accessTokenMapper.selectByAccessToken(token)).thenReturn(null);

        assertNull(service.removeAccessToken(token));
        assertNull(service.removeAccessToken(token));
        assertThrows(ServiceException.class, () -> service.checkAccessToken(token));
        assertNull(redisDAO.peek(token));
    }

    private static OAuth2AccessTokenDO token(String accessToken) {
        return new OAuth2AccessTokenDO()
                .setId(71L)
                .setAccessToken(accessToken)
                .setRefreshToken("synthetic-refresh-token")
                .setExpiresTime(LocalDateTime.now().plusMinutes(5));
    }

    private static void inject(Object target, String fieldName, Object value)
            throws ReflectiveOperationException {
        Field field = OAuth2TokenServiceImpl.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static final class InMemoryAccessTokenRedisDAO extends OAuth2AccessTokenRedisDAO {
        private final Map<String, OAuth2AccessTokenDO> entries = new HashMap<>();
        private final Map<String, Integer> deleteCounts = new HashMap<>();

        void put(OAuth2AccessTokenDO accessTokenDO) {
            entries.put(accessTokenDO.getAccessToken(), accessTokenDO);
        }

        OAuth2AccessTokenDO peek(String accessToken) {
            return entries.get(accessToken);
        }

        int deleteCount(String accessToken) {
            return deleteCounts.getOrDefault(accessToken, 0);
        }

        @Override
        public OAuth2AccessTokenDO get(String accessToken) {
            return entries.get(accessToken);
        }

        @Override
        public void set(OAuth2AccessTokenDO accessTokenDO) {
            put(accessTokenDO);
        }

        @Override
        public void delete(String accessToken) {
            entries.remove(accessToken);
            deleteCounts.merge(accessToken, 1, Integer::sum);
        }
    }
}
