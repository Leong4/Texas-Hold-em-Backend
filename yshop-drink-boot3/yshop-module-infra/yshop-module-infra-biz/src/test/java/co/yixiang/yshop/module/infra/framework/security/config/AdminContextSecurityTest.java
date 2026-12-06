package co.yixiang.yshop.module.infra.framework.security.config;

import co.yixiang.yshop.framework.security.config.AuthorizeRequestsCustomizer;
import co.yixiang.yshop.framework.web.config.WebProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AdminContextSecurityTest {
    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WebMvcAutoConfiguration.class))
            .withUserConfiguration(Fixture.class, SecurityConfiguration.class, Routes.class);

    @Test
    void absentOrBlankAdminContextDoesNotGrantApplicationWideAccess() {
        for (String[] properties : new String[][] { {}, {"spring.boot.admin.context-path="} }) {
            runner.withPropertyValues(properties).run(context -> {
                assertThat(context).hasNotFailed();
                var mvc = MockMvcBuilders.webAppContextSetup(context)
                        .addFilters(context.getBean(FilterChainProxy.class)).build();
                mvc.perform(get("/private")).andExpect(status().isUnauthorized());
                mvc.perform(get("/ops/status")).andExpect(status().isUnauthorized());
                mvc.perform(get("/actuator/health")).andExpect(status().isOk());
            });
        }
    }

    @Test
    void concreteAdminContextRetainsItsExistingPublicScope() {
        runner.withPropertyValues("spring.boot.admin.context-path=/ops").run(context -> {
            assertThat(context).hasNotFailed();
            var mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean(FilterChainProxy.class)).build();
            mvc.perform(get("/ops/status")).andExpect(status().isOk());
            mvc.perform(get("/private")).andExpect(status().isUnauthorized());
        });
    }

    @Test
    void rootWildcardAndRelativeAdminContextsAreRejected() {
        for (String path : new String[] {"/", "/**", "ops", "/{name}"}) {
            runner.withPropertyValues("spring.boot.admin.context-path=" + path).run(context ->
                    assertThat(context).hasFailed());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class Fixture {
        @Bean
        WebProperties webProperties() {
            WebProperties properties = new WebProperties();
            properties.setAdminUi(new WebProperties.Ui());
            return properties;
        }

        @Bean
        SecurityFilterChain chain(HttpSecurity http, AuthorizeRequestsCustomizer customizer) throws Exception {
            http.authorizeHttpRequests(registry -> {
                customizer.customize(registry);
                registry.anyRequest().authenticated();
            });
            http.exceptionHandling(handling -> handling.authenticationEntryPoint(
                    (request, response, exception) -> response.sendError(HttpStatus.UNAUTHORIZED.value())));
            return http.build();
        }
    }

    @RestController
    static class Routes {
        @GetMapping({"/private", "/ops/status", "/actuator/health"})
        String get() { return "fixture"; }
    }
}
