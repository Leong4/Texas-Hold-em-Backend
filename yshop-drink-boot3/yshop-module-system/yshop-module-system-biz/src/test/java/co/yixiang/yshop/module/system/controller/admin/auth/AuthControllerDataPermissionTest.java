package co.yixiang.yshop.module.system.controller.admin.auth;

import co.yixiang.yshop.framework.datapermission.core.aop.DataPermissionAnnotationInterceptor;
import co.yixiang.yshop.framework.datapermission.core.aop.DataPermissionContextHolder;
import org.aopalliance.intercept.MethodInvocation;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AuthControllerDataPermissionTest {

    private final DataPermissionAnnotationInterceptor interceptor = new DataPermissionAnnotationInterceptor();

    @BeforeEach
    void setUp() {
        DataPermissionContextHolder.clear();
        interceptor.getDataPermissionCache().clear();
    }

    @Test
    void getPermissionInfoDisablesDataPermissionForCurrentUserLookup() throws Throwable {
        AuthController controller = new AuthController();
        Method method = AuthController.class.getMethod("getPermissionInfo");
        MethodInvocation invocation = mock(MethodInvocation.class);
        when(invocation.getThis()).thenReturn(controller);
        when(invocation.getMethod()).thenReturn(method);
        when(invocation.proceed()).thenAnswer(ignored -> {
            assertNotNull(DataPermissionContextHolder.get());
            assertFalse(DataPermissionContextHolder.get().enable());
            return "permission-info";
        });

        assertEquals("permission-info", interceptor.invoke(invocation));
        assertNull(DataPermissionContextHolder.get());
    }

}
