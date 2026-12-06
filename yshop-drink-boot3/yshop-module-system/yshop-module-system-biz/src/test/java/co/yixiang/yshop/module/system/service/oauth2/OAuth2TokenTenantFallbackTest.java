package co.yixiang.yshop.module.system.service.oauth2;

import co.yixiang.yshop.framework.common.enums.UserTypeEnum;
import co.yixiang.yshop.framework.tenant.core.context.TenantContextHolder;
import co.yixiang.yshop.module.system.dal.dataobject.oauth2.OAuth2AccessTokenDO;
import co.yixiang.yshop.module.system.dal.dataobject.user.AdminUserDO;
import co.yixiang.yshop.module.system.dal.redis.oauth2.OAuth2AccessTokenRedisDAO;
import co.yixiang.yshop.module.system.dal.mysql.oauth2.OAuth2AccessTokenMapper;
import co.yixiang.yshop.module.system.dal.mysql.oauth2.OAuth2RefreshTokenMapper;
import co.yixiang.yshop.module.system.service.oauth2.OAuth2ClientService;
import co.yixiang.yshop.module.system.service.user.AdminUserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 无租户头登录链的令牌租户回填：上下文为空时，ADMIN 令牌须以用户行租户为准（2026-11-10）。
 */
class OAuth2TokenTenantFallbackTest {

    private OAuth2TokenServiceImpl service;
    private AdminUserService adminUserService;
    private OAuth2AccessTokenMapper accessTokenMapper;
    private OAuth2AccessTokenRedisDAO accessTokenRedisDAO;

    @BeforeEach
    void setUp() {
        service = new OAuth2TokenServiceImpl();
        adminUserService = mock(AdminUserService.class);
        accessTokenMapper = mock(OAuth2AccessTokenMapper.class);
        accessTokenRedisDAO = mock(OAuth2AccessTokenRedisDAO.class);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "adminUserService", adminUserService);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "oauth2AccessTokenMapper", accessTokenMapper);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "oauth2AccessTokenRedisDAO", accessTokenRedisDAO);
        TenantContextHolder.clear();
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    private OAuth2AccessTokenDO captureCreatedToken(Long userTenantId) {
        when(adminUserService.getUser(9100L)).thenAnswer(inv -> {
            AdminUserDO user = new AdminUserDO();
            user.setId(9100L);
            user.setTenantId(userTenantId);
            return user;
        });
        OAuth2ClientService clientService =
                mock(OAuth2ClientService.class);
        co.yixiang.yshop.module.system.dal.dataobject.oauth2.OAuth2ClientDO client =
                new co.yixiang.yshop.module.system.dal.dataobject.oauth2.OAuth2ClientDO();
        client.setClientId("default");
        client.setStatus(0);
        client.setAccessTokenValiditySeconds(3600);
        client.setRefreshTokenValiditySeconds(7200);
        when(clientService.validOAuthClientFromCache("default")).thenReturn(client);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "oauth2ClientService", clientService);
        org.springframework.test.util.ReflectionTestUtils.setField(service, "oauth2RefreshTokenMapper",
                org.mockito.Mockito.mock(OAuth2RefreshTokenMapper.class));
        org.springframework.test.util.ReflectionTestUtils.setField(service, "storeShopMapper",
                org.mockito.Mockito.mock(co.yixiang.yshop.module.store.dal.mysql.storeshop.StoreShopMapper.class));
        OAuth2AccessTokenDO token = service.createAccessToken(9100L, UserTypeEnum.ADMIN.getValue(), "default", null);
        return token;
    }

    @Test
    void adminTokenFallsBackToUserTenantWhenContextMissing() {
        OAuth2AccessTokenDO token = captureCreatedToken(1L);
        assertEquals(1L, token.getTenantId());
    }

    @Test
    void adminTokenKeepsContextTenantWhenPresent() {
        TenantContextHolder.setTenantId(2L);
        // 用户行是 1，但上下文已显式给出 2：以请求上下文为准（不劫持多租户后台操作）。
        OAuth2AccessTokenDO token = captureCreatedToken(1L);
        assertEquals(2L, token.getTenantId());
    }
}
