package co.yixiang.yshop.framework.security.config;

import co.yixiang.yshop.framework.security.core.filter.TokenAuthenticationFilter;
import co.yixiang.yshop.framework.web.config.WebProperties;
import jakarta.annotation.security.PermitAll;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.FilterChainProxy;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Synthetic HTTP/method-security contract for Boot 3.2 to 4.1 migration checks.
 * This fixture does not validate production RBAC, login, token parsing, or token contents.
 */
class SecurityPolicyMigrationContractTest {

    private final WebApplicationContextRunner contextRunner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(WebMvcAutoConfiguration.class))
            .withUserConfiguration(FixtureConfiguration.class, YshopWebSecurityConfigurerAdapter.class);

    @Test
    void realSecurityChainEnforcesDefaultsMethodRulesAndStatelessPost() throws Exception {
        withMockMvc((context, mockMvc) -> {
            mockMvc.perform(get("/admin-api/contract/protected"))
                    .andExpect(status().isUnauthorized());

            mockMvc.perform(get("/admin-api/contract/protected")
                            .with(user("fixture-user")))
                    .andExpect(status().isOk())
                    .andExpect(content().string("admin-protected"));

            mockMvc.perform(post("/admin-api/contract/protected")
                            .contentType(MediaType.TEXT_PLAIN)
                            .content("fixture")
                            .with(user("fixture-user")))
                    .andExpect(status().isOk())
                    .andExpect(content().string("admin-post-protected"));

            mockMvc.perform(get("/admin-api/contract/edit")
                            .with(user("fixture-user")))
                    .andExpect(status().isForbidden());

            mockMvc.perform(get("/admin-api/contract/edit")
                            .with(user("fixture-editor").authorities(
                                    new SimpleGrantedAuthority("fixture:edit"))))
                    .andExpect(status().isOk())
                    .andExpect(content().string("edit-authorized"));

            MvcResult result = mockMvc.perform(get("/admin-api/contract/protected")
                            .with(user("fixture-user")))
                    .andReturn();
            assertThat(result.getRequest().getSession(false)).isNull();
        });
    }

    @Test
    void permitAllIsMethodSpecificAndDoesNotOverrideMethodSecurity() throws Exception {
        withMockMvc((context, mockMvc) -> {
            mockMvc.perform(get("/admin-api/contract/permit-get"))
                    .andExpect(status().isOk())
                    .andExpect(content().string("permit-get"));

            mockMvc.perform(post("/admin-api/contract/permit-get"))
                    .andExpect(status().isUnauthorized());

            // /app-api/** is HTTP-permitted by the production chain. Method security still denies
            // an authenticated principal that lacks the fixture authority.
            mockMvc.perform(get("/app-api/contract/method-protected"))
                    .andExpect(status().isUnauthorized());

            mockMvc.perform(get("/app-api/contract/method-protected")
                            .with(user("fixture-user")))
                    .andExpect(status().isForbidden());

            mockMvc.perform(get("/app-api/contract/method-protected")
                            .with(user("fixture-app-user").authorities(
                                    new SimpleGrantedAuthority("fixture:app"))))
                    .andExpect(status().isOk())
                    .andExpect(content().string("app-method-authorized"));
        });
    }

    @Test
    void configuredPublicPathsRemainVisibleButDeepUnknownStaticPathsStayProtected() throws Exception {
        withMockMvc((context, mockMvc) -> {
            mockMvc.perform(get("/admin-api/contract/configured-public"))
                    .andExpect(status().isOk())
                    .andExpect(content().string("configured-public"));

            mockMvc.perform(get("/admin-api/contract/customizer-public"))
                    .andExpect(status().isOk())
                    .andExpect(content().string("customizer-public"));

            // The root-only /*.css rule permits this path through security; MVC then returns 404.
            mockMvc.perform(get("/fixture.css"))
                    .andExpect(status().isNotFound());

            mockMvc.perform(get("/assets/nested/fixture.css"))
                    .andExpect(status().isUnauthorized());
        });
    }

    private void withMockMvc(MockMvcConsumer consumer) throws Exception {
        contextRunner.run(context -> {
            assertThat(context).hasNotFailed();
            assertThat(context).hasSingleBean(SecurityFilterChain.class);
            assertThat(context.getBean("springSecurityFilterChain"))
                    .isInstanceOf(FilterChainProxy.class);
            MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(
                            (WebApplicationContext) context.getSourceApplicationContext())
                    .apply(springSecurity())
                    .build();
            consumer.accept(context, mockMvc);
        });
    }

    @FunctionalInterface
    private interface MockMvcConsumer {
        void accept(org.springframework.context.ApplicationContext context, MockMvc mockMvc) throws Exception;
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebSecurity
    @Import(FixtureController.class)
    static class FixtureConfiguration {

        @Bean
        WebProperties webProperties() {
            WebProperties properties = new WebProperties();
            properties.setAppApi(new WebProperties.Api("/app-api", "**"));
            properties.setAdminApi(new WebProperties.Api("/admin-api", "**"));
            properties.setAdminUi(new WebProperties.Ui());
            return properties;
        }

        @Bean
        SecurityProperties securityProperties() {
            SecurityProperties properties = new SecurityProperties();
            properties.setPermitAllUrls(List.of("/admin-api/contract/configured-public"));
            return properties;
        }

        @Bean
        AuthenticationEntryPoint fixtureAuthenticationEntryPoint() {
            return (request, response, exception) -> response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
        }

        @Bean
        AccessDeniedHandler fixtureAccessDeniedHandler() {
            return (request, response, exception) -> response.sendError(HttpServletResponse.SC_FORBIDDEN);
        }

        @Bean
        TokenAuthenticationFilter fixtureTokenAuthenticationFilter(SecurityProperties properties) {
            return new ForwardOnlyTokenAuthenticationFilter(properties);
        }

        @Bean
        AuthorizeRequestsCustomizer fixtureAuthorizeRequestsCustomizer() {
            return new AuthorizeRequestsCustomizer() {
                @Override
                public void customize(AuthorizeHttpRequestsConfigurer<HttpSecurity>
                                              .AuthorizationManagerRequestMatcherRegistry requests) {
                    requests.requestMatchers("/admin-api/contract/customizer-public").permitAll();
                }
            };
        }
    }

    @RestController
    static class FixtureController {

        @GetMapping("/admin-api/contract/protected")
        String protectedGet() {
            return "admin-protected";
        }

        @PostMapping("/admin-api/contract/protected")
        String protectedPost() {
            return "admin-post-protected";
        }

        @PermitAll
        @GetMapping("/admin-api/contract/permit-get")
        String permitGet() {
            return "permit-get";
        }

        @PostMapping("/admin-api/contract/permit-get")
        String permitGetPost() {
            return "permit-get-post";
        }

        @GetMapping("/admin-api/contract/edit")
        @PreAuthorize("hasAuthority('fixture:edit')")
        String edit() {
            return "edit-authorized";
        }

        @GetMapping("/admin-api/contract/configured-public")
        String configuredPublic() {
            return "configured-public";
        }

        @GetMapping("/admin-api/contract/customizer-public")
        String customizerPublic() {
            return "customizer-public";
        }

        @GetMapping("/app-api/contract/method-protected")
        @PreAuthorize("hasAuthority('fixture:app')")
        String appMethodProtected() {
            return "app-method-authorized";
        }
    }

    private static class ForwardOnlyTokenAuthenticationFilter extends TokenAuthenticationFilter {

        ForwardOnlyTokenAuthenticationFilter(SecurityProperties properties) {
            super(properties, null, null);
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                        FilterChain chain) throws ServletException, IOException {
            chain.doFilter(request, response);
        }
    }
}
