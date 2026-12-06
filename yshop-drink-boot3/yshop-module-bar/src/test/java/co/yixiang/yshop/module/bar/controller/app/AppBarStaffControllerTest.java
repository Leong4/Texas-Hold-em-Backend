package co.yixiang.yshop.module.bar.controller.app;

import co.yixiang.yshop.framework.common.pojo.PageParam;
import co.yixiang.yshop.framework.security.core.annotations.PreAuthenticated;
import co.yixiang.yshop.module.bar.service.BarStaffProperties;
import co.yixiang.yshop.module.bar.service.BarStaffReadService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AppBarStaffControllerTest {
    @Test void everyEndpointIsAuthenticatedReadOnlyAndDelegatesToScopedService() throws Exception {
        var service = mock(BarStaffReadService.class);
        var context = new BarStaffReadService.Context(false, List.of(), List.of());
        when(service.context()).thenReturn(context);
        var controller = new AppBarStaffController(service);
        assertEquals(context, controller.context().getData());
        var page = new PageParam();
        controller.orders(1001L, page); controller.inventory(1001L, page);
        verify(service).context(); verify(service).orders(1001L, page); verify(service).inventory(1001L, page);
        assertEquals(3, AppBarStaffController.class.getDeclaredMethods().length);
        for (var method : AppBarStaffController.class.getDeclaredMethods()) {
            assertNotNull(method.getAnnotation(PreAuthenticated.class));
            assertNotNull(method.getAnnotation(GetMapping.class));
            assertNull(method.getAnnotation(PostMapping.class));
        }
    }

    @Test void serverPropertiesBindExplicitMemberAdminAndTenantWithoutAnyDefaultGrant() {
        var source = new MapConfigurationPropertySource(Map.of(
                "yshop.bar.staff.enabled", "true",
                "yshop.bar.staff.bindings.33.admin-user-id", "9003",
                "yshop.bar.staff.bindings.33.tenant-id", "1"));
        var properties = new Binder(source).bind("yshop.bar.staff", Bindable.of(BarStaffProperties.class)).get();
        assertTrue(properties.isEnabled());
        assertEquals(9003L, properties.getBindings().get(33L).getAdminUserId());
        assertEquals(1L, properties.getBindings().get(33L).getTenantId());
        assertNull(properties.getBindings().get(9003L));
    }
}
