package co.yixiang.yshop.framework.swagger.config;

import co.yixiang.yshop.framework.apilog.core.service.ApiErrorLogFrameworkService;
import co.yixiang.yshop.framework.jackson.config.YshopJacksonAutoConfiguration;
import co.yixiang.yshop.framework.web.config.YshopWebAutoConfiguration;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.xiaoymin.knife4j.spring.configuration.Knife4jAutoConfiguration;
import org.junit.jupiter.api.Test;
import org.springdoc.core.configuration.SpringDocConfiguration;
import org.springdoc.core.properties.SpringDocConfigProperties;
import org.springdoc.core.properties.SwaggerUiConfigProperties;
import org.springdoc.core.properties.SwaggerUiOAuthProperties;
import org.springdoc.webmvc.core.configuration.MultipleOpenApiSupportConfiguration;
import org.springdoc.webmvc.core.configuration.SpringDocWebMvcConfiguration;
import org.springdoc.webmvc.ui.SwaggerConfig;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.jackson2.autoconfigure.Jackson2AutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration;
import org.springframework.boot.tomcat.TomcatWebServer;
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.boot.webmvc.autoconfigure.DispatcherServletAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.URI;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Real Tomcat and real HTTP, bound to loopback:0; only synthetic explicit beans, no DB or Redis. */
class SwaggerServletContainerContractTest {
    @Test
    void actualServletRegistrationKeepsGlobalCorsBeforeKnife4jAndServesDocumentation() throws Exception {
        try (var context = new SpringApplicationBuilder(Fixture.class)
                .web(WebApplicationType.SERVLET).registerShutdownHook(false)
                .run("--spring.config.location=optional:classpath:/river-contract-no-config/",
                        "--spring.config.name=river-contract-no-config",
                        "--spring.application.name=synthetic-swagger-servlet",
                        "--spring.main.banner-mode=off",
                        "--yshop.web.admin-ui.url=https://admin.example.invalid",
                        "--knife4j.enable=true", "--knife4j.cors=true",
                        "--springdoc.api-docs.enabled=true", "--springdoc.swagger-ui.enabled=true")) {
            var servlet = assertInstanceOf(ServletWebServerApplicationContext.class, context);
            var server = assertInstanceOf(TomcatWebServer.class, servlet.getWebServer());
            int port = server.getPort();
            assertTrue(port > 0 && port != 48081 && port != 3306 && port != 6379);
            assertEquals(1, server.getTomcat().getService().findConnectors().length);
            var connector = server.getTomcat().getConnector();
            var protocol = assertInstanceOf(org.apache.coyote.AbstractProtocol.class, connector.getProtocolHandler());
            assertEquals("127.0.0.1", protocol.getAddress().getHostAddress());
            assertEquals(port, connector.getLocalPort());
            assertNotNull(context.getBean("corsFilterBean"));
            assertNotNull(context.getBean("knife4jCorsFilter"));

            String origin = "https://servlet-contract.example.invalid";
            HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .proxy(new java.net.ProxySelector() {
                        @Override public List<Proxy> select(URI uri) { return List.of(Proxy.NO_PROXY); }
                        @Override public void connectFailed(URI uri, java.net.SocketAddress address, java.io.IOException error) { }
                    }).build();
            var preflight = client.send(request(port, "/admin-api/swagger-fixture/ping")
                    .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                    .header("Origin", origin)
                    .header("Access-Control-Request-Method", "GET")
                    .header("Access-Control-Request-Headers", "Authorization,tenant-id").build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, preflight.statusCode());
            assertEquals(List.of(origin), preflight.headers().allValues("Access-Control-Allow-Origin"));
            assertEquals(List.of("true"), preflight.headers().allValues("Access-Control-Allow-Credentials"));
            assertTrue(preflight.headers().allValues("Access-Control-Max-Age").isEmpty(),
                    "global registration must win; isolated Knife4j fallback sets 10000");
            for (String header : List.of("Access-Control-Allow-Origin", "Access-Control-Allow-Credentials",
                    "Access-Control-Allow-Headers", "Access-Control-Allow-Methods")) {
                assertEquals(1, preflight.headers().allValues(header).size(), "duplicate CORS header " + header);
            }
            assertTrue(preflight.headers().firstValue("Access-Control-Allow-Methods").orElseThrow().contains("GET"));
            String headers = preflight.headers().firstValue("Access-Control-Allow-Headers").orElseThrow()
                    .toLowerCase(java.util.Locale.ROOT);
            assertTrue(headers.contains("authorization") && headers.contains("tenant-id"));
            var docs = client.send(request(port, "/v3/api-docs").GET().build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, docs.statusCode());
            var document = new ObjectMapper().readTree(docs.body());
            assertTrue(document.path("openapi").asText().startsWith("3."));
            assertTrue(document.path("paths").has("/admin-api/swagger-fixture/ping"));
            assertTrue(document.path("x-openapi").isObject());
        }
    }

    private static HttpRequest.Builder request(int port, String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .timeout(Duration.ofSeconds(10));
    }

    @Configuration(proxyBeanMethods = false)
    @ImportAutoConfiguration({Jackson2AutoConfiguration.class, JacksonAutoConfiguration.class,
            HttpMessageConvertersAutoConfiguration.class, DispatcherServletAutoConfiguration.class,
            WebMvcAutoConfiguration.class, RestTemplateAutoConfiguration.class,
            SpringDocConfiguration.class, SpringDocConfigProperties.class,
            SpringDocWebMvcConfiguration.class, MultipleOpenApiSupportConfiguration.class,
            SwaggerConfig.class, SwaggerUiConfigProperties.class, SwaggerUiOAuthProperties.class,
            YshopJacksonAutoConfiguration.class, YshopWebAutoConfiguration.class,
            YshopKnife4jBoot4AutoConfiguration.class, Knife4jAutoConfiguration.class})
    static class Fixture {
        @Bean TomcatServletWebServerFactory loopbackFactory() throws Exception {
            var factory = new TomcatServletWebServerFactory(0);
            factory.setAddress(InetAddress.getByName("127.0.0.1"));
            return factory;
        }
        @Bean SwaggerContractController controller() { return new SwaggerContractController(); }
        @Bean ApiErrorLogFrameworkService errors() {
            return org.mockito.Mockito.mock(ApiErrorLogFrameworkService.class);
        }
    }
}
