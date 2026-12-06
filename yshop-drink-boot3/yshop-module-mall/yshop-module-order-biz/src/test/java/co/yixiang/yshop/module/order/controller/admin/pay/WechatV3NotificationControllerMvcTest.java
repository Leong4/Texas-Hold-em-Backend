package co.yixiang.yshop.module.order.controller.admin.pay;

import co.yixiang.yshop.framework.apilog.core.service.ApiErrorLogFrameworkService;
import co.yixiang.yshop.framework.common.enums.WebFilterOrderEnum;
import co.yixiang.yshop.framework.security.config.AuthorizeRequestsCustomizer;
import co.yixiang.yshop.framework.security.config.YshopSecurityAutoConfiguration;
import co.yixiang.yshop.framework.security.config.YshopWebSecurityConfigurerAdapter;
import co.yixiang.yshop.framework.tenant.config.TenantProperties;
import co.yixiang.yshop.framework.tenant.core.security.TenantSecurityWebFilter;
import co.yixiang.yshop.framework.tenant.core.service.TenantFrameworkService;
import co.yixiang.yshop.framework.tenant.core.web.TenantContextWebFilter;
import co.yixiang.yshop.framework.web.config.YshopWebAutoConfiguration;
import co.yixiang.yshop.module.order.service.storeorder.WechatV3OrderPaymentService;
import co.yixiang.yshop.module.order.service.storeorder.WechatV3OrderRefundService;
import co.yixiang.yshop.module.pay.v3.api.WechatPaymentFact;
import co.yixiang.yshop.module.pay.v3.api.WechatRefundFact;
import co.yixiang.yshop.module.pay.v3.api.WechatV3Gateway;
import co.yixiang.yshop.module.pay.v3.api.WechatV3NotificationRequest;
import co.yixiang.yshop.module.system.api.oauth2.OAuth2TokenApi;
import co.yixiang.yshop.module.system.api.permission.PermissionApi;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exercises the real web-prefix, Spring Security, and tenant servlet filters for the public callback routes. */
@WebMvcTest(WechatV3NotificationController.class)
@ContextConfiguration(classes = WechatV3NotificationControllerMvcTest.MvcContext.class)
@Import({YshopWebAutoConfiguration.class, YshopSecurityAutoConfiguration.class,
        YshopWebSecurityConfigurerAdapter.class, WechatV3NotificationController.class,
        WechatV3NotificationControllerMvcTest.TenantFilterConfig.class})
@TestPropertySource(properties = {
        "spring.application.name=wechat-v3-callback-test",
        "yshop.web.admin-ui.url=http://localhost",
        "yshop.tenant.enable=true",
        "yshop.tenant.ignore-urls[0]=/admin-api/pay/wechat/v3/notify/payment",
        "yshop.tenant.ignore-urls[1]=/admin-api/pay/wechat/v3/notify/refund"
})
class WechatV3NotificationControllerMvcTest {

    @org.springframework.boot.SpringBootConfiguration
    static class MvcContext { }

    private static final String CALLBACK = "/admin-api/pay/wechat/v3/notify/payment";
    private static final String REFUND_CALLBACK = "/admin-api/pay/wechat/v3/notify/refund";

    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(TenantProperties.class)
    static class TenantFilterConfig {
        @Bean(name = "authorizeRequestsCustomizers")
        List<AuthorizeRequestsCustomizer> authorizeRequestsCustomizers() { return List.of(); }

        @Bean
        RestTemplateBuilder restTemplateBuilder() { return new RestTemplateBuilder(); }

        @Bean
        FilterRegistrationBean<TenantContextWebFilter> tenantContextWebFilter() {
            FilterRegistrationBean<TenantContextWebFilter> registration = new FilterRegistrationBean<>();
            registration.setFilter(new TenantContextWebFilter());
            registration.setOrder(WebFilterOrderEnum.TENANT_CONTEXT_FILTER);
            return registration;
        }

        @Bean
        FilterRegistrationBean<TenantSecurityWebFilter> tenantSecurityWebFilter(
                TenantProperties properties,
                co.yixiang.yshop.framework.web.config.WebProperties webProperties,
                co.yixiang.yshop.framework.web.core.handler.GlobalExceptionHandler exceptionHandler,
                TenantFrameworkService tenantService) {
            FilterRegistrationBean<TenantSecurityWebFilter> registration = new FilterRegistrationBean<>();
            registration.setFilter(new TenantSecurityWebFilter(properties, webProperties, exceptionHandler, tenantService));
            registration.setOrder(WebFilterOrderEnum.TENANT_SECURITY_FILTER);
            return registration;
        }
    }

    @Autowired private MockMvc mvc;
    @org.springframework.test.context.bean.override.mockito.MockitoBean private WechatV3Gateway gateway;
    @org.springframework.test.context.bean.override.mockito.MockitoBean private WechatV3OrderPaymentService payments;
    @org.springframework.test.context.bean.override.mockito.MockitoBean private WechatV3OrderRefundService refunds;
    @org.springframework.test.context.bean.override.mockito.MockitoBean private co.yixiang.yshop.module.order.service.recharge.MemberRechargeService recharges;
    @org.springframework.test.context.bean.override.mockito.MockitoBean private ApiErrorLogFrameworkService apiErrorLogs;
    @org.springframework.test.context.bean.override.mockito.MockitoBean private OAuth2TokenApi oauthTokens;
    @org.springframework.test.context.bean.override.mockito.MockitoBean private PermissionApi permissionApi;
    @org.springframework.test.context.bean.override.mockito.MockitoBean private TenantFrameworkService tenantService;

    @Test
    void callbackUsesAdminPrefixIsAnonymousAndIgnoresMissingTenantOnlyForItsConfiguredRoute() throws Exception {
        WechatPaymentFact fact = new WechatPaymentFact("trade-1", "transaction-1", "wx-test", "1900000001",
                1000L, "CNY", "SUCCESS", java.time.OffsetDateTime.parse("2026-10-29T12:00:00+08:00"));
        when(gateway.parsePaymentNotification(any(WechatV3NotificationRequest.class))).thenReturn(fact);
        mvc.perform(post(CALLBACK)
                        .contentType("application/json")
                        .content("{\"resource\":{}}")
                        .header("Wechatpay-Timestamp", "1")
                        .header("Wechatpay-Nonce", "n")
                        .header("Wechatpay-Serial", "s")
                        .header("Wechatpay-Signature", "signature"))
                .andExpect(status().isNoContent());
        verify(payments, times(1)).applyPaymentFact(fact);

        WechatRefundFact refundFact = new WechatRefundFact("trade-1", "refund-1", "refund-id-1", "transaction-1",
                "wx-test", "1900000001", 1000L, 1000L, "CNY", "SUCCESS",
                java.time.OffsetDateTime.parse("2026-10-29T12:01:00+08:00"));
        when(gateway.parseRefundNotification(any(WechatV3NotificationRequest.class))).thenReturn(refundFact);
        mvc.perform(post(REFUND_CALLBACK)
                        .contentType("application/json")
                        .content("{\"resource\":{}}")
                        .header("Wechatpay-Timestamp", "1")
                        .header("Wechatpay-Nonce", "n")
                        .header("Wechatpay-Serial", "s")
                        .header("Wechatpay-Signature", "signature"))
                .andExpect(status().isNoContent());
        verify(refunds, times(1)).applyRefundFact(refundFact);
        verify(tenantService, never()).validTenant(any());
    }

    @Test
    void invalidSignatureMissingHeadersBadContentTypeAndNearbyPathNeverReturnSuccess() throws Exception {
        when(gateway.parsePaymentNotification(any(WechatV3NotificationRequest.class)))
                .thenThrow(new IllegalArgumentException("signature rejected"));
        mvc.perform(post(CALLBACK)
                        .contentType("application/json")
                        .content("{}")
                        .header("Wechatpay-Timestamp", "1")
                        .header("Wechatpay-Nonce", "n")
                        .header("Wechatpay-Serial", "s")
                        .header("Wechatpay-Signature", "bad"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(CALLBACK).contentType("application/json").content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(CALLBACK)
                        .contentType("application/json")
                        .content("")
                        .header("Wechatpay-Timestamp", "1")
                        .header("Wechatpay-Nonce", "n")
                        .header("Wechatpay-Serial", "s")
                        .header("Wechatpay-Signature", "empty-body"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(CALLBACK).contentType("text/plain").content("{}")
                        .header("Wechatpay-Timestamp", "1")
                        .header("Wechatpay-Nonce", "n")
                        .header("Wechatpay-Serial", "s")
                        .header("Wechatpay-Signature", "valid"))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(post("/admin-api/pay/wechat/v3/notify/payment/other")
                        .contentType("application/json").content("{}"))
                .andExpect(status().isOk())
                .andExpect(result -> org.junit.jupiter.api.Assertions.assertTrue(
                        result.getResponse().getContentAsString().contains("\"code\":401")));
        verify(payments, never()).applyPaymentFact(any());
    }

    @Test
    void uncommittedOrderProcessingFailureReturnsServerErrorForWechatRetry() throws Exception {
        when(gateway.parsePaymentNotification(any(WechatV3NotificationRequest.class)))
                .thenReturn(new WechatPaymentFact("trade-1", "transaction-1", "wx-test", "1900000001",
                        1000L, "CNY", "SUCCESS", java.time.OffsetDateTime.parse("2026-10-29T12:00:00+08:00")));
        doThrow(new IllegalStateException("transaction failed")).when(payments).applyPaymentFact(any());
        mvc.perform(post(CALLBACK)
                        .contentType("application/json")
                        .content("{}")
                        .header("Wechatpay-Timestamp", "1")
                        .header("Wechatpay-Nonce", "n")
                        .header("Wechatpay-Serial", "s")
                        .header("Wechatpay-Signature", "valid"))
                .andExpect(status().isInternalServerError());
    }
}
