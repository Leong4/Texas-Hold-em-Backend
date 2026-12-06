package co.yixiang.e2eproof.test;

import jakarta.annotation.security.PermitAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.AnnotatedBeanDefinitionReader;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.boot.web.server.WebServer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.server.ResponseStatusException;

import javax.sql.DataSource;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class BarHttpE2EProofConfigurationTest {

    private static final byte[] NONCE = HexFormat.of().parseHex("11".repeat(32));
    private static final byte[] KEY = HexFormat.of().parseHex("22".repeat(32));
    private static final String SERVER_UUID = "00000000-0000-0000-0000-000000000001";

    @Test
    void proofReadsReadOnlyDatasourceTupleAndBindsTheActualHttpPort() throws Exception {
        Path datadir = Path.of(System.getProperty("java.io.tmpdir")).toRealPath();
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        ResultSet rows = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);
        when(statement.executeQuery(anyString())).thenReturn(rows);
        when(rows.next()).thenReturn(true);
        when(rows.getInt(1)).thenReturn(52002);
        when(rows.getString(2)).thenReturn(datadir.toString());
        when(rows.getString(3)).thenReturn(SERVER_UUID);
        when(rows.getString(4)).thenReturn("bar_http_e2e_isolated");

        var context = new BarHttpE2EProofTestConfiguration.ProofRunContext(NONCE, KEY);
        var controller = new BarHttpE2EProofController(context, dataSource, () -> 52001);
        var response = controller.proof(HexFormat.of().formatHex(NONCE));

        assertEquals(1, response.version());
        assertEquals(HexFormat.of().formatHex(NONCE), response.nonce());
        assertEquals(52001, response.httpPort());
        assertEquals(52002, response.mysqlPort());
        assertEquals(datadir.toString(), response.datadir());
        assertEquals(SERVER_UUID, response.serverUuid());
        assertEquals("bar_http_e2e_isolated", response.database());
        assertTrue(response.mac().matches("[0-9a-f]{64}"));
        assertEquals(
                BarHttpE2EProofTestConfiguration.computeMac(
                        KEY, NONCE, 52001, 52002, datadir.toString(), SERVER_UUID, "bar_http_e2e_isolated"),
                response.mac());

        verify(connection).setReadOnly(true);
        verify(statement).setQueryTimeout(2);
        verify(statement).executeQuery(BarHttpE2EProofTestConfiguration.INSTANCE_QUERY);
    }

    @Test
    void absentOrMismatchedNonceIsRejectedBeforeAnyDatabaseRead() {
        DataSource dataSource = mock(DataSource.class);
        AtomicInteger portReads = new AtomicInteger();
        var controller = new BarHttpE2EProofController(
                new BarHttpE2EProofTestConfiguration.ProofRunContext(NONCE, KEY),
                dataSource,
                () -> {
                    portReads.incrementAndGet();
                    return 52001;
                });
        byte[] wrongNonce = HexFormat.of().parseHex("33".repeat(32));

        assertThrows(
                ResponseStatusException.class,
                () -> controller.proof(HexFormat.of().formatHex(wrongNonce)));

        verifyNoInteractions(dataSource);
        assertEquals(0, portReads.get());
    }

    @Test
    void hmacChangesWhenAnyBoundTargetComponentChanges() {
        String base = BarHttpE2EProofTestConfiguration.computeMac(
                KEY, NONCE, 52001, 52002, "/isolated/mysql", SERVER_UUID, "bar_http_e2e_isolated");
        assertNotEquals(base, BarHttpE2EProofTestConfiguration.computeMac(
                KEY, NONCE, 52003, 52002, "/isolated/mysql", SERVER_UUID, "bar_http_e2e_isolated"));
        assertNotEquals(base, BarHttpE2EProofTestConfiguration.computeMac(
                KEY, NONCE, 52001, 52002, "/isolated/mysql", SERVER_UUID, "other_schema"));
        assertNotEquals(base, BarHttpE2EProofTestConfiguration.computeMac(
                KEY, NONCE, 52001, 52002, "/isolated/mysql", "00000000-0000-0000-0000-000000000002", "bar_http_e2e_isolated"));
        assertNotEquals(base, BarHttpE2EProofTestConfiguration.computeMac(
                KEY, NONCE, 52001, 52002, "/other/mysql", SERVER_UUID, "bar_http_e2e_isolated"));
    }

    @Test
    void canonicalMacMatchesSharedCrossLanguageGoldenVector() {
        assertEquals(
                "aa1bbbd226abcc9e57dc09e86061235eb92604faf5270dd3cb9d88fd14b85537",
                BarHttpE2EProofTestConfiguration.computeMac(
                        KEY,
                        NONCE,
                        52001,
                        52002,
                        "/tmp/river-proof-vector",
                        SERVER_UUID,
                        "bar_http_e2e_isolated"));
    }

    @Test
    void incompleteProofContextIsRejectedAndInputArraysAreCopied() {
        assertThrows(IllegalArgumentException.class,
                () -> new BarHttpE2EProofTestConfiguration.ProofRunContext(null, KEY));
        assertThrows(IllegalArgumentException.class,
                () -> new BarHttpE2EProofTestConfiguration.ProofRunContext(NONCE, new byte[8]));

        byte[] suppliedNonce = NONCE.clone();
        var context = new BarHttpE2EProofTestConfiguration.ProofRunContext(suppliedNonce, KEY);
        suppliedNonce[0] = 0;
        byte[] returnedNonce = context.nonce();
        returnedNonce[0] = 0;
        assertArrayEquals(NONCE, context.nonce());
    }

    @Test
    void runnerSuppliesTheProofContextAsAnInMemoryBean() {
        var runContext = new BarHttpE2EProofTestConfiguration.ProofRunContext(NONCE, KEY);
        try (GenericApplicationContext context = new GenericApplicationContext()) {
            BarHttpE2EProofTestConfiguration.registerRunContext(context, runContext);
            context.refresh();
            assertSame(runContext, context.getBean(BarHttpE2EProofTestConfiguration.ProofRunContext.class));
        }
    }

    @Test
    void routeIsOnlyAnExplicitTestHandlerWithPermitAll() throws Exception {
        var method = BarHttpE2EProofController.class.getMethod("proof", String.class);
        assertTrue(method.isAnnotationPresent(PermitAll.class));
        GetMapping mapping = method.getAnnotation(GetMapping.class);
        assertEquals(BarHttpE2EProofTestConfiguration.PROOF_PATH, mapping.value()[0]);
        assertEquals(String.class, method.getParameterTypes()[0]);
        RequestHeader header = method.getParameters()[0].getAnnotation(RequestHeader.class);
        assertEquals(BarHttpE2EProofTestConfiguration.NONCE_HEADER, header.name());
        assertTrue(header.required());
    }

    @Test
    void defaultProductionComponentScanCannotDiscoverTheTestController() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(RestController.class));
        for (String basePackage : Set.of("co.yixiang.yshop.server", "co.yixiang.yshop.module")) {
            var candidates = scanner.findCandidateComponents(basePackage);
            assertTrue(candidates.stream().map(BeanDefinition::getBeanClassName)
                    .noneMatch(BarHttpE2EProofController.class.getName()::equals));
        }
    }

    @Test
    void explicitlyImportedTestConfigurationRegistersExactlyOneProofMapping() {
        DataSource dataSource = mock(DataSource.class);
        WebServer webServer = mock(WebServer.class);
        when(webServer.getPort()).thenReturn(52001);
        ServletWebServerApplicationContext serverContext = mock(ServletWebServerApplicationContext.class);
        when(serverContext.getWebServer()).thenReturn(webServer);
        var runContext = new BarHttpE2EProofTestConfiguration.ProofRunContext(NONCE, KEY);

        try (GenericApplicationContext context = new GenericApplicationContext()) {
            BarHttpE2EProofTestConfiguration.registerRunContext(context, runContext);
            context.registerBean(DataSource.class, () -> dataSource);
            context.registerBean(ServletWebServerApplicationContext.class, () -> serverContext);
            new AnnotatedBeanDefinitionReader(context).register(BarHttpE2EProofTestConfiguration.class);
            context.refresh();

            var handlerMapping = new RequestMappingHandlerMapping();
            handlerMapping.setApplicationContext(context);
            handlerMapping.afterPropertiesSet();
            long proofMappings = handlerMapping.getHandlerMethods().keySet().stream()
                    .filter(BarHttpE2EProofConfigurationTest::mapsProofPath)
                    .count();
            assertEquals(1, proofMappings);
        }
    }

    private static boolean mapsProofPath(RequestMappingInfo mapping) {
        if (mapping.getPathPatternsCondition() != null) {
            return mapping.getPathPatternsCondition().getPatterns().stream()
                    .anyMatch(pattern -> BarHttpE2EProofTestConfiguration.PROOF_PATH.equals(pattern.getPatternString()));
        }
        return mapping.getPatternsCondition() != null
                && mapping.getPatternsCondition().getPatterns().contains(BarHttpE2EProofTestConfiguration.PROOF_PATH);
    }
}
