package co.yixiang.yshop.framework.jackson.config;

import co.yixiang.yshop.framework.common.pojo.CommonResult;
import co.yixiang.yshop.framework.common.util.servlet.ServletUtils;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.Isolated;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.converter.autoconfigure.HttpMessageConvertersAutoConfiguration;
import org.springframework.boot.jackson.autoconfigure.JacksonAutoConfiguration;
import org.springframework.boot.jackson2.autoconfigure.Jackson2AutoConfiguration;
import org.springframework.boot.restclient.RestTemplateBuilder;
import org.springframework.boot.restclient.autoconfigure.RestTemplateAutoConfiguration;
import org.springframework.boot.webmvc.autoconfigure.WebMvcAutoConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.TimeZone;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Synthetic HTTP JSON contract; no component scan, authentication, database or network. */
@Isolated("temporarily fixes the fixture timezone and restores it after the class")
class RiverJsonHttpContractTest {
    private static final LocalDateTime WHEN = LocalDateTime.of(2026, 11, 4, 3, 4, 5);
    private static final long EXPECTED_TIME = Instant.parse("2026-11-03T19:04:05Z").toEpochMilli();
    private static TimeZone previousZone;

    @BeforeAll
    static void useDeclaredFixtureTimezone() {
        previousZone = TimeZone.getDefault();
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
    }

    @AfterAll
    static void restoreTimezone() {
        TimeZone.setDefault(previousZone);
    }

    private final WebApplicationContextRunner runner = new WebApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, Jackson2AutoConfiguration.class,
                    HttpMessageConvertersAutoConfiguration.class, WebMvcAutoConfiguration.class,
                    RestTemplateAutoConfiguration.class))
            .withUserConfiguration(Fixture.class, YshopJacksonAutoConfiguration.class);

    @Test
    void preservesExactIntegerAssetsLargeIdsDatesEnumsAndNullsOnHttpResponse() {
        runner.run(context -> {
            assertNull(context.getStartupFailure());
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
            String body = mvc.perform(get("/fixture/json")).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            JsonNode envelope = new ObjectMapper().readTree(body);
            assertEquals(0, envelope.get("code").intValue());
            JsonNode data = envelope.get("data");
            assertTrue(data.get("id").isTextual());
            assertEquals(Long.toString(Long.MAX_VALUE), data.get("id").textValue());
            assertTrue(data.get("safeBoundary").isTextual(), "preserve existing boundary encoding");
            assertEquals("9007199254740991", data.get("safeBoundary").textValue());
            assertTrue(data.get("payableFen").isIntegralNumber());
            assertEquals(1, data.get("payableFen").intValue());
            assertTrue(data.get("drinkCardTenths").isIntegralNumber());
            assertEquals(15, data.get("drinkCardTenths").longValue());
            assertEquals(0, new BigDecimal("0.10").compareTo(data.get("displayAmount").decimalValue()));
            assertEquals(EXPECTED_TIME, data.get("when").longValue());
            JsonNode values = data.get("longBoundaries");
            assertEquals(6, values.size());
            for (int index = 0; index < 2; index++) {
                assertTrue(values.get(index).isIntegralNumber());
            }
            assertEquals(9007199254740990L, values.get(0).longValue());
            assertEquals(-9007199254740990L, values.get(1).longValue());
            List<String> encoded = List.of("9007199254740991", "-9007199254740991",
                    Long.toString(Long.MAX_VALUE), Long.toString(Long.MIN_VALUE));
            for (int index = 0; index < encoded.size(); index++) {
                assertTrue(values.get(index + 2).isTextual());
                assertEquals(encoded.get(index), values.get(index + 2).textValue());
            }
            assertEquals("PAID", data.get("state").textValue());
            assertTrue(data.has("optional") && data.get("optional").isNull());
        });
    }

    @Test
    void preservesStringIdAndIntegerTimestampRequestRoundTrip() {
        runner.run(context -> {
            assertNull(context.getStartupFailure());
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
            long time = EXPECTED_TIME;
            String request = "{\"id\":\"9223372036854775807\",\"payableFen\":1,\"drinkCardTenths\":15,\"when\":" + time + "}";
            String body = mvc.perform(post("/fixture/json").contentType(MediaType.APPLICATION_JSON).content(request))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
            JsonNode data = new ObjectMapper().readTree(body).get("data");
            assertEquals("9223372036854775807", data.get("id").textValue());
            assertEquals(1, data.get("payableFen").intValue());
            assertEquals(15, data.get("drinkCardTenths").longValue());
            assertEquals(time, data.get("when").longValue());
        });
    }

    @Test
    void preservesBusinessErrorEnvelopeHttpStatusAndRejectsMalformedNumericInput() {
        runner.run(context -> {
            assertNull(context.getStartupFailure());
            MockMvc mvc = MockMvcBuilders.webAppContextSetup(context).build();
            String body = mvc.perform(get("/fixture/error")).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            JsonNode error = new ObjectMapper().readTree(body);
            assertEquals(510100001, error.get("code").intValue());
            assertEquals("fixture confirmation required", error.get("msg").textValue());
            mvc.perform(post("/fixture/json").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"payableFen\":\"not-a-number\"}")).andExpect(status().isBadRequest());
        });
    }

    @Test
    void realRestTemplateBuilderUsesRiverJsonConvertersForLargeLongTimestampAndNull() {
        runner.run(context -> {
            assertNull(context.getStartupFailure());
            RestTemplate client = context.getBean(RestTemplateBuilder.class).build();
            MockRestServiceServer server = MockRestServiceServer.bindTo(client).build();
            String expectedJson = "{\"id\":\"" + Long.MAX_VALUE + "\",\"when\":"
                    + EXPECTED_TIME + ",\"optional\":null}";
            server.expect(requestTo("https://river-json.example.invalid/fixture"))
                    .andExpect(method(HttpMethod.POST))
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                    .andExpect(content().json(expectedJson, true))
                    .andRespond(withSuccess(expectedJson, MediaType.APPLICATION_JSON));

            RestTemplatePayload response = client.postForObject(
                    "https://river-json.example.invalid/fixture",
                    new RestTemplatePayload(Long.MAX_VALUE, WHEN, null), RestTemplatePayload.class);

            assertNotNull(response);
            assertEquals(Long.MAX_VALUE, response.id());
            assertEquals(WHEN, response.when());
            assertNull(response.optional());
            server.verify();
        });
    }

    @Test
    void servletUtilsWritesChineseJsonUsingUtf8ResponseBytes() {
        runner.run(context -> {
            assertNull(context.getStartupFailure());
            MockHttpServletResponse response = new MockHttpServletResponse();
            ServletUtils.writeJSON(response, new Utf8Payload("河岸酒馆", null));

            byte[] body = response.getContentAsByteArray();
            String json = new String(body, StandardCharsets.UTF_8);
            MediaType contentType = MediaType.parseMediaType(response.getContentType());
            assertTrue(MediaType.APPLICATION_JSON.isCompatibleWith(contentType));
            assertEquals(StandardCharsets.UTF_8, contentType.getCharset());
            assertEquals("UTF-8", response.getCharacterEncoding());
            assertTrue(json.contains("\"label\":\"河岸酒馆\""));
            assertTrue(json.contains("\"optional\":null"));
            assertArrayEquals(json.getBytes(StandardCharsets.UTF_8), body);
        });
    }

    @Configuration(proxyBeanMethods = false)
    static class Fixture {
        @Bean ContractController contractController() { return new ContractController(); }
    }

    @RestController
    static class ContractController {
        @GetMapping("/fixture/json")
        public CommonResult<Response> read() {
            return CommonResult.success(new Response(Long.MAX_VALUE, 9007199254740991L,
                    1, 15, new BigDecimal("0.10"), WHEN, State.PAID, null,
                    List.of(9007199254740990L, -9007199254740990L, 9007199254740991L,
                            -9007199254740991L, Long.MAX_VALUE, Long.MIN_VALUE)));
        }
        @PostMapping("/fixture/json")
        public CommonResult<Request> echo(@RequestBody Request value) { return CommonResult.success(value); }
        @GetMapping("/fixture/error")
        public CommonResult<Object> error() { return CommonResult.error(510100001, "fixture confirmation required"); }
    }

    enum State { PAID }
    record Response(long id, long safeBoundary, int payableFen, long drinkCardTenths,
                    BigDecimal displayAmount, LocalDateTime when, State state, String optional,
                    List<Long> longBoundaries) { }
    record Request(long id, int payableFen, long drinkCardTenths, LocalDateTime when) { }
    record RestTemplatePayload(long id, LocalDateTime when, String optional) { }
    record Utf8Payload(String label, String optional) { }
}
