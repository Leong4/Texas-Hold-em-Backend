package co.yixiang.yshop.module.system.api.user;

import co.yixiang.yshop.module.system.dal.dataobject.user.AdminUserDO;
import co.yixiang.yshop.module.system.service.user.AdminUserService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AdminUserApiTenantTest {
    @Test void actualInternalDtoConversionPreservesTenantAndMissingAccount() throws Exception {
        var users = mock(AdminUserService.class);
        var account = new AdminUserDO(); account.setId(9003L); account.setTenantId(2L); account.setStatus(0);
        when(users.getUser(9003L)).thenReturn(account);
        var api = new AdminUserApiImpl(); ReflectionTestUtils.setField(api, "userService", users);
        assertEquals(2L, api.getUser(9003L).getTenantId());
        assertEquals(9003L, api.getUser(9003L).getId());
        var json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(api.getUser(9003L));
        assertFalse(json.contains("tenantId"));
        assertTrue(json.contains("9003"));
        assertNull(api.getUser(1L));
    }
}
