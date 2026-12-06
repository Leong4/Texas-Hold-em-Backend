package co.yixiang.yshop.framework.swagger.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.xiaoymin.knife4j.annotations.ApiOperationSupport;
import com.github.xiaoymin.knife4j.annotations.ApiSupport;
import com.github.xiaoymin.knife4j.extend.filter.basic.JakartaServletSecurityBasicAuthFilter;
import com.github.xiaoymin.knife4j.spring.configuration.Knife4jAutoConfiguration;
import com.github.xiaoymin.knife4j.spring.extension.Knife4jOpenApiCustomizer;
import com.github.xiaoymin.knife4j.spring.filter.JakartaProductionSecurityFilter;
import co.yixiang.yshop.framework.jackson.config.YshopJacksonAutoConfiguration;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.models.OpenAPI;
import org.junit.jupiter.api.Test;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.models.GroupedOpenApi;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springdoc.core.properties.SwaggerUiOAuthProperties;
import org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springdoc.webmvc.ui.SwaggerConfig;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.jackson2.autoconfigure.Jackson2AutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.filter.CorsFilter;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collection;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Contract test for the Boot 4 / Springdoc 3 / Knife4j 4.5 integration.
 * All HTTP, API and markdown data are synthetic and served in MockMvc.
 */
class SwaggerMigrationContractTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String FIXTURE_PACKAGE = "co.yixiang.yshop.framework.swagger.config";
    private static final String SYNTHETIC_ORIGIN = "https://swagger-contract.example.invalid";
    private static final String[] BASE_PROPERTIES = {
            "knife4j.enable=true",
            "knife4j.cors=true",
            "knife4j.setting.language=ZH_CN",
            "knife4j.setting.enableOpenApi=true",
            "knife4j.documents[0].group=fixture-scan",
            "knife4j.documents[0].name=synthetic-guide",
            "knife4j.documents[0].locations=classpath:knife4j-contract.md",
            "springdoc.api-docs.enabled=true",
            "springdoc.swagger-ui.enabled=true",
            "yshop.swagger.title=Synthetic Swagger Contract",
            "yshop.swagger.description=Local synthetic documentation fixture",
            "yshop.swagger.author=Contract Test",
            "yshop.swagger.version=1.0-test",
            "yshop.swagger.url=https://swagger-contract.example.invalid",
            "yshop.swagger.email=contract@example.invalid",
            "yshop.swagger.license=Synthetic",
            "yshop.swagger.license-url=https://license.example.invalid"
    };

    private static final String[] GROUP_SET_PROPERTIES = {
            "springdoc.group-configs[0].group=fixture-scan",
            "springdoc.group-configs[0].packages-to-scan=" + FIXTURE_PACKAGE
    };

    @Test
    void enabledAdapterServesOpenApiOverHttpWithAnEmptySpringdocGroupSet() {
        runner(true).run(context -> {
            assertNull(context.getStartupFailure());
            SpringDocConfigProperties springDoc = context.getBean(SpringDocConfigProperties.class);
            // Springdoc synthesizes configs for GroupedOpenApi beans; explicitly arrange the empty-set boundary.
            springDoc.setGroupConfigs(Set.of());
            assertNotNull(springDoc.getGroupConfigs());
            assertTrue(springDoc.getGroupConfigs().isEmpty());
            assertNotEquals(Knife4jOpenApiCustomizer.class,
                    context.getBean(Knife4jOpenApiCustomizer.class).getClass());

            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
            JsonNode document = openApi(mvc, "/v3/api-docs");

            assertTrue(document.path("openapi").asText().startsWith("3."));
            assertTrue(document.path("paths").isObject());
            assertTrue(document.path("x-openapi").isObject());
        });
    }

    @Test
    void groupConfigSetScansApiSupportAndPreservesTagAndKnife4jExtensions() {
        runner(true, GROUP_SET_PROPERTIES).run(context -> {
            assertNull(context.getStartupFailure());
            Set<SpringDocConfigProperties.GroupConfig> groupConfigs =
                    context.getBean(SpringDocConfigProperties.class).getGroupConfigs();
            assertNotNull(groupConfigs);
            assertEquals(Set.of("all", "swagger-contract", "fixture-scan"),
                    groupConfigs.stream().map(SpringDocConfigProperties.GroupConfig::getGroup)
                            .collect(java.util.stream.Collectors.toSet()));
            SpringDocConfigProperties.GroupConfig groupConfig = groupConfigs.stream()
                    .filter(group -> "fixture-scan".equals(group.getGroup())).findFirst().orElseThrow();
            assertEquals("fixture-scan", groupConfig.getGroup());
            assertTrue(groupConfig.getPackagesToScan().contains(FIXTURE_PACKAGE));

            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
            JsonNode document = openApi(mvc, "/v3/api-docs/fixture-scan");
            assertTrue(document.path("paths").has("/admin-api/swagger-fixture/ping"));

            JsonNode tag = findTag(document, "Synthetic Swagger Fixture");
            assertNotNull(tag);
            assertEquals("Synthetic contract-only API tag description", tag.path("description").asText());
            assertEquals(41, tag.path("x-order").asInt());

            JsonNode knife4j = document.path("x-openapi");
            assertTrue(knife4j.path("x-setting").isObject());
            assertEquals("zh-CN", knife4j.path("x-setting").path("language").asText());
            JsonNode markdownFiles = knife4j.path("x-markdownFiles");
            assertTrue(markdownFiles.isArray());
            assertEquals(1, markdownFiles.size());
            JsonNode guide = markdownFiles.get(0);
            assertEquals("fixture-scan", guide.path("group").asText());
            assertEquals("synthetic-guide", guide.path("name").asText());
            assertEquals(1, guide.path("children").size());
            assertEquals("Synthetic contract guide", guide.path("children").get(0).path("title").asText());
            assertTrue(guide.path("children").get(0).path("content").asText().contains("This markdown body exists only to verify the Knife4j x-markdownFiles extension."));
        });
    }

    @Test
    void productionGroupedApiKeepsTenantAuthorizationAndVendorOperationExtensions() {
        runner(true).run(context -> {
            assertNull(context.getStartupFailure());
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
            JsonNode document = openApi(mvc, "/v3/api-docs/swagger-contract");
            JsonNode operation = document.path("paths").path("/admin-api/swagger-fixture/ping").path("get");
            assertTrue(operation.isObject());

            Set<String> parameterNames = new java.util.HashSet<>();
            operation.path("parameters").forEach(parameter -> parameterNames.add(parameter.path("name").asText()));
            assertTrue(parameterNames.contains("Authorization"));
            assertTrue(parameterNames.contains("tenant-id"));
            assertEquals(17, operation.path("x-order").asInt());
            assertEquals("Synthetic Endpoint Author", operation.path("x-author").asText());
        });
    }

    @Test
    void basicAuthProtectsKnife4jAndSpringdocStaticResources() {
        runner(true,
                "knife4j.basic.enable=true",
                "knife4j.basic.username=synthetic-user",
                "knife4j.basic.password=synthetic-pass").run(context -> {
            assertNull(context.getStartupFailure());
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean(JakartaServletSecurityBasicAuthFilter.class))
                    .build();

            MockHttpServletResponse rejected = mvc.perform(get("/doc.html"))
                    .andReturn().getResponse();
            assertEquals(401, rejected.getStatus());
            assertTrue(rejected.getHeader(HttpHeaders.WWW_AUTHENTICATE).startsWith("Basic"));

            String basic = Base64.getEncoder().encodeToString(
                    "synthetic-user:synthetic-pass".getBytes(StandardCharsets.UTF_8));
            String authorization = "Basic " + basic;
            String knife4jHtml = mvc.perform(get("/doc.html").header(HttpHeaders.AUTHORIZATION, authorization))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertFalse(knife4jHtml.isBlank());

            String springdocHtml = mvc.perform(get("/swagger-ui/index.html")
                            .header(HttpHeaders.AUTHORIZATION, authorization))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
            assertFalse(springdocHtml.isBlank());
        });
    }

    @Test
    void knife4jProductionDocumentFilterKeepsItsGuardAndVendorStatus() {
        runner(true, "knife4j.production=true").run(context -> {
            assertNull(context.getStartupFailure());
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(context.getBean(JakartaProductionSecurityFilter.class))
                    .build();

            MockHttpServletResponse response = mvc.perform(get("/doc.html"))
                    .andReturn().getResponse();
            assertEquals(200, response.getStatus());
            assertEquals("You do not have permission to access this page",
                    response.getContentAsString(StandardCharsets.UTF_8));
        });
    }

    @Test
    void isolatedKnife4jCorsKeepsItsMaxAgeAndDoesNotDuplicateHeaders() {
        runner(true).run(context -> {
            assertNull(context.getStartupFailure());
            Collection<CorsFilter> filters = context.getBeansOfType(CorsFilter.class).values();
            assertEquals(1, filters.size(), "the project adapter must make Knife4j's vendor filter back off");
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                    .addFilters(filters.iterator().next())
                    .build();

            MockHttpServletResponse response = mvc.perform(options("/admin-api/swagger-fixture/ping")
                            .header("Origin", SYNTHETIC_ORIGIN)
                            .header("Access-Control-Request-Method", "GET")
                            .header("Access-Control-Request-Headers", "Authorization,tenant-id"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse();

            assertEquals(SYNTHETIC_ORIGIN, response.getHeader("Access-Control-Allow-Origin"));
            assertEquals("true", response.getHeader("Access-Control-Allow-Credentials"));
            assertTrue(response.getHeader("Access-Control-Allow-Methods").contains("GET"));
            String allowedHeaders = response.getHeader("Access-Control-Allow-Headers").toLowerCase();
            assertTrue(allowedHeaders.contains("authorization"));
            assertTrue(allowedHeaders.contains("tenant-id"));
            assertEquals("10000", response.getHeader("Access-Control-Max-Age"));
            for (String header : List.of("Access-Control-Allow-Origin", "Access-Control-Allow-Credentials",
                    "Access-Control-Allow-Methods", "Access-Control-Allow-Headers", "Access-Control-Max-Age")) {
                assertEquals(1, response.getHeaders(header).size(), "duplicate CORS value for " + header);
            }
        });
    }

    @Test
    void globalYshopCorsRunsFirstAndKeepsItsExistingProductionHeaderPolicy() {
        runner(true)
                .withConfiguration(AutoConfigurations.of(
                        co.yixiang.yshop.framework.web.config.YshopWebAutoConfiguration.class,
                        org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration.class))
                .withBean(co.yixiang.yshop.framework.apilog.core.service.ApiErrorLogFrameworkService.class,
                        () -> org.mockito.Mockito.mock(
                                co.yixiang.yshop.framework.apilog.core.service.ApiErrorLogFrameworkService.class))
                .withPropertyValues("spring.application.name=synthetic-swagger-cors",
                        "yshop.web.admin-ui.url=https://admin.example.invalid")
                .run(context -> {
                    assertNull(context.getStartupFailure());
                    org.springframework.boot.web.servlet.FilterRegistrationBean<?> registration =
                            context.getBean("corsFilterBean", org.springframework.boot.web.servlet.FilterRegistrationBean.class);
                    assertEquals(Integer.MIN_VALUE, registration.getOrder());
                    CorsFilter globalFilter = org.junit.jupiter.api.Assertions.assertInstanceOf(
                            CorsFilter.class, registration.getFilter());
                    CorsFilter knife4jFilter = context.getBean("knife4jCorsFilter", CorsFilter.class);
                    MockMvc mvc = MockMvcBuilders.webAppContextSetup(context)
                            .addFilters(globalFilter, knife4jFilter).build();
                    MockHttpServletResponse response = mvc.perform(options("/admin-api/swagger-fixture/ping")
                                    .header("Origin", SYNTHETIC_ORIGIN)
                                    .header("Access-Control-Request-Method", "GET")
                                    .header("Access-Control-Request-Headers", "Authorization,tenant-id"))
                            .andExpect(status().isOk()).andReturn().getResponse();
                    assertEquals(SYNTHETIC_ORIGIN, response.getHeader("Access-Control-Allow-Origin"));
                    assertEquals("true", response.getHeader("Access-Control-Allow-Credentials"));
                    assertNull(response.getHeader("Access-Control-Max-Age"),
                            "the first global filter has no configured max-age; the vendor filter must not change it");
                    for (String header : List.of("Access-Control-Allow-Origin", "Access-Control-Allow-Credentials",
                            "Access-Control-Allow-Methods", "Access-Control-Allow-Headers")) {
                        assertEquals(1, response.getHeaders(header).size());
                    }
                });
    }

    @Test
    void vendorOnlyNegativeControlReproducesTheSpringdocSetLinkageFailure() {
        runner(false).run(context -> {
            assertNull(context.getStartupFailure());
            SpringDocConfigProperties springDoc = context.getBean(SpringDocConfigProperties.class);
            // Springdoc synthesizes configs for GroupedOpenApi beans; explicitly arrange the empty-set boundary.
            springDoc.setGroupConfigs(Set.of());
            assertTrue(springDoc.getGroupConfigs().isEmpty());
            Knife4jOpenApiCustomizer vendorCustomizer = context.getBean(Knife4jOpenApiCustomizer.class);
            assertEquals(Knife4jOpenApiCustomizer.class, vendorCustomizer.getClass());

            assertThrows(NoSuchMethodError.class, () -> vendorCustomizer.customise(new OpenAPI()));
        });
    }

    private static WebApplicationContextRunner runner(boolean includeProjectAdapter, String... extraProperties) {
        List<Class<?>> autoConfigurations = new ArrayList<>(List.of(
                Jackson2AutoConfiguration.class,
                JacksonAutoConfiguration.class,
                HttpMessageConvertersAutoConfiguration.class,
                WebMvcAutoConfiguration.class,
                SpringDocConfiguration.class,
                SpringDocConfigProperties.class,
                SpringDocWebMvcConfiguration.class,
                MultipleOpenApiSupportConfiguration.class,
                SwaggerConfig.class,
                SwaggerUiConfigProperties.class,
                SwaggerUiOAuthProperties.class,
                Knife4jAutoConfiguration.class,
                YshopSwaggerAutoConfiguration.class));
        if (includeProjectAdapter) {
            autoConfigurations.add(YshopKnife4jBoot4AutoConfiguration.class);
        }
        return new WebApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(autoConfigurations.toArray(Class<?>[]::new)))
                .withUserConfiguration(SwaggerFixtureConfiguration.class, YshopJacksonAutoConfiguration.class)
                .withPropertyValues(BASE_PROPERTIES)
                .withPropertyValues(extraProperties);
    }

    private static JsonNode openApi(MockMvc mvc, String path) throws Exception {
        MvcResult result = mvc.perform(get(path).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andReturn();
        return JSON.readTree(result.getResponse().getContentAsByteArray());
    }

    private static JsonNode findTag(JsonNode document, String name) {
        for (JsonNode tag : document.path("tags")) {
            if (name.equals(tag.path("name").asText())) {
                return tag;
            }
        }
        return null;
    }

    @Configuration(proxyBeanMethods = false)
    static class SwaggerFixtureConfiguration {
        @Bean
        SwaggerContractController swaggerContractController() {
            return new SwaggerContractController();
        }

        @Bean
        GroupedOpenApi swaggerContractGroup() {
            return YshopSwaggerAutoConfiguration.buildGroupedOpenApi("swagger-contract", "swagger-fixture");
        }
    }
}

@RestController
@Tag(name = "Synthetic Swagger Fixture", description = "Synthetic contract-only API tag description")
@ApiSupport(order = 41, author = "Synthetic Controller Author")
class SwaggerContractController {

    @GetMapping("/admin-api/swagger-fixture/ping")
    @ApiOperationSupport(order = 17, author = "Synthetic Endpoint Author")
    public String ping() {
        return "synthetic";
    }
}
