package co.yixiang.yshop.module.member.api.user;

import co.yixiang.yshop.module.member.dal.dataobject.user.MemberUserDO;
import co.yixiang.yshop.module.member.service.user.MemberUserService;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class MemberUserApiTenantTest {
    @Test void actualMapstructConversionPreservesTenantAndMissingAccount() throws Exception {
        var users = mock(MemberUserService.class);
        var account = new MemberUserDO(); account.setId(33L); account.setTenantId(2L); account.setStatus(0);
        when(users.getUser(33L)).thenReturn(account);
        var api = new MemberUserApiImpl(); ReflectionTestUtils.setField(api, "userService", users);
        assertEquals(2L, api.getUser(33L).getTenantId());
        assertEquals(33L, api.getUser(33L).getId());
        var json = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(api.getUser(33L));
        assertFalse(json.contains("tenantId"));
        assertTrue(json.contains("33"));
        assertNull(api.getUser(1L));
    }
}
