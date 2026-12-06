package co.yixiang.yshop.module.member.controller.app.auth;

import co.yixiang.yshop.framework.apilog.core.annotation.ApiAccessLog;
import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.module.member.enums.ErrorCodeConstants;
import co.yixiang.yshop.module.member.service.auth.MemberAuthService;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.core.annotation.Order;
import org.springframework.core.Ordered;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AppAuthControllerSensitiveLogTest {

    private final MemberAuthService authService = mock(MemberAuthService.class);
    private final GlobalExceptionSpy globalExceptionSpy = new GlobalExceptionSpy();
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        AppMiniProgramAuthController controller = new AppMiniProgramAuthController();
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "authService", authService);
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "isActive", Boolean.FALSE);
        AppAuthController legacyController = new AppAuthController();
        org.springframework.test.util.ReflectionTestUtils.setField(legacyController, "authService", authService);
        mockMvc = MockMvcBuilders.standaloneSetup(controller, legacyController)
                // Put the broad resolver first to verify that the narrow priority is effective.
                .setControllerAdvice(globalExceptionSpy, new MiniProgramAuthRequestExceptionAdvice())
                .build();
        globalExceptionSpy.calls = 0;
    }

    @Test
    void miniProgramLoginRoutesKeepMetadataButSuppressRequestAndResponseBodies() throws Exception {
        assertMetadataOnly(AppMiniProgramAuthController.class.getMethod("weixinMiniAppLogin2",
                co.yixiang.yshop.module.member.controller.app.auth.vo.AppWeixinMiniLoginVO.class));
        assertMetadataOnly(AppMiniProgramAuthController.class.getMethod("weixinMiniAppLogin3",
                co.yixiang.yshop.module.member.controller.app.auth.vo.AppWxMiniLoginVO.class));
        assertMetadataOnly(AppAuthController.class.getMethod("smsLogin",
                co.yixiang.yshop.module.member.controller.app.auth.vo.AppAuthSmsLoginReqVO.class));
        assertMetadataOnly(AppAuthController.class.getMethod("weixinMiniAppLogin",
                co.yixiang.yshop.module.member.controller.app.auth.vo.AppAuthWeixinMiniAppLoginReqVO.class));
    }

    @Test
    void malformedAndInvalidMiniProgramBodiesUseFixedErrorBeforeBroadResolver() throws Exception {
        assertSafeMalformedBody("/member/auth/auth-session", "{\"code\":\"SENSITIVE_LOGIN_SENTINEL");
        assertSafeMalformedBody("/member/auth/auth-miniapp-login", "{\"encryptedData\":\"SENSITIVE_LOGIN_SENTINEL");
        assertSafeMalformedBody("/member/auth/auth-session", "{\"code\":\"\"}");
    }

    @Test
    void legacyAndSmsLoginMalformedBodiesAlsoAvoidBroadRawBodyResolver() throws Exception {
        assertSafeMalformedBody("/member/auth/weixin-mini-app-login", "{\"code\":\"SENSITIVE_LOGIN_SENTINEL");
        assertSafeMalformedBody("/member/auth/weixin-mini-app-login", "{}");
        assertSafeMalformedBody("/member/auth/sms-login", "{\"code\":\"SENSITIVE_LOGIN_SENTINEL");
        assertSafeMalformedBody("/member/auth/sms-login", "{}");
    }

    private void assertSafeMalformedBody(String route, String body) throws Exception {
        String response = mockMvc.perform(post(route).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertTrue(response.contains(Integer.toString(ErrorCodeConstants.MINI_AUTH_LOGIN_BAD.getCode())));
        assertFalse(response.contains("SENSITIVE_LOGIN_SENTINEL"));
        assertEquals(0, globalExceptionSpy.calls);
    }

    private void assertMetadataOnly(java.lang.reflect.Method method) {
        ApiAccessLog annotation = method.getAnnotation(ApiAccessLog.class);
        assertNotNull(annotation);
        assertTrue(annotation.enable());
        assertFalse(annotation.requestEnable());
        assertFalse(annotation.responseEnable());
    }

    @RestControllerAdvice
    @Order(Ordered.LOWEST_PRECEDENCE)
    static class GlobalExceptionSpy {
        int calls;

        @ExceptionHandler(Exception.class)
        CommonResult<?> catchAll(Exception ignored) {
            calls++;
            return CommonResult.error(500, "global");
        }
    }
}
