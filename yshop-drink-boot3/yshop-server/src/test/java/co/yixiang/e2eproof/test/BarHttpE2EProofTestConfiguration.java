package co.yixiang.e2eproof.test;

import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.annotation.security.PermitAll;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import javax.sql.DataSource;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HexFormat;
import java.util.Objects;
import java.util.function.IntSupplier;

/** Test-classpath-only proof endpoint. It is not component-scanned in production. */
@TestConfiguration(proxyBeanMethods = false)
public class BarHttpE2EProofTestConfiguration {

    public static final String PROOF_PATH = "/__test/bar-http-e2e/proof";
    public static final String NONCE_HEADER = "X-Bar-E2E-Nonce";
    static final String INSTANCE_QUERY = "SELECT @@port, @@datadir, @@server_uuid, DATABASE()";
    private static final byte[] MESSAGE_PREFIX = "bar-http-e2e-proof-v1\0".getBytes(StandardCharsets.US_ASCII);

    /** The runner passes this in memory; this class never reads environment or YAML credentials. */
    public record ProofRunContext(byte[] nonce, byte[] hmacKey) {
        public ProofRunContext {
            if (nonce == null || nonce.length != 32 || hmacKey == null || hmacKey.length != 32) {
                throw new IllegalArgumentException("proof context rejected");
            }
            nonce = nonce.clone();
            hmacKey = hmacKey.clone();
        }

        @Override
        public byte[] nonce() {
            return nonce.clone();
        }

        @Override
        public byte[] hmacKey() {
            return hmacKey.clone();
        }

        @Override
        public String toString() {
            return "ProofRunContext{configured=true}";
        }
    }

    @Bean
    BarHttpE2EProofController barHttpE2EProofController(
            ProofRunContext runContext,
            DataSource dataSource,
            ServletWebServerApplicationContext serverContext) {
        return new BarHttpE2EProofController(runContext, dataSource, () -> serverContext.getWebServer().getPort());
    }

    /** Register the exact in-memory run context before the test ApplicationContext refreshes. */
    public static void registerRunContext(GenericApplicationContext context, ProofRunContext runContext) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(runContext, "runContext");
        context.registerBean(ProofRunContext.class, () -> runContext);
    }

    public record ProofResponse(
            int version,
            String nonce,
            @JsonProperty("http_port") int httpPort,
            @JsonProperty("mysql_port") int mysqlPort,
            String datadir,
            @JsonProperty("server_uuid") String serverUuid,
            String database,
            String mac) {
    }

    record InstanceTuple(int mysqlPort, String datadir, String serverUuid, String database) {
    }

    static InstanceTuple readInstanceTuple(DataSource dataSource) throws SQLException, IOException {
        try (Connection connection = dataSource.getConnection()) {
            connection.setReadOnly(true);
            try (Statement statement = connection.createStatement()) {
                statement.setQueryTimeout(2);
                try (ResultSet rows = statement.executeQuery(INSTANCE_QUERY)) {
                    if (!rows.next()) {
                        throw new SQLException("proof tuple unavailable");
                    }
                    int mysqlPort = rows.getInt(1);
                    String rawDatadir = rows.getString(2);
                    String serverUuid = rows.getString(3);
                    String database = rows.getString(4);
                    if (!isHighPort(mysqlPort)
                            || rawDatadir == null || rawDatadir.isBlank()
                            || serverUuid == null || serverUuid.isBlank()
                            || database == null || database.isBlank()) {
                        throw new SQLException("proof tuple rejected");
                    }
                    String canonicalDatadir = Path.of(rawDatadir).toRealPath().toString();
                    return new InstanceTuple(mysqlPort, canonicalDatadir, serverUuid, database);
                }
            }
        }
    }

    static String computeMac(
            byte[] key,
            byte[] nonce,
            int httpPort,
            int mysqlPort,
            String datadir,
            String serverUuid,
            String database) {
        try {
            byte[] message = canonicalMessage(nonce, httpPort, mysqlPort, datadir, serverUuid, database);
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.clone(), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(message));
        } catch (Exception ignored) {
            throw new IllegalStateException("proof rejected");
        }
    }

    private static byte[] canonicalMessage(
            byte[] nonce,
            int httpPort,
            int mysqlPort,
            String datadir,
            String serverUuid,
            String database) throws IOException {
        byte[][] fields = {
                nonce,
                Integer.toString(httpPort).getBytes(StandardCharsets.US_ASCII),
                Integer.toString(mysqlPort).getBytes(StandardCharsets.US_ASCII),
                datadir.getBytes(StandardCharsets.UTF_8),
                serverUuid.getBytes(StandardCharsets.UTF_8),
                database.getBytes(StandardCharsets.UTF_8)
        };
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.write(MESSAGE_PREFIX);
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            for (byte[] field : fields) {
                output.writeInt(field.length);
                output.write(field);
            }
        }
        return bytes.toByteArray();
    }

    static byte[] decodeNonce(String value) {
        if (value == null || !value.matches("[0-9a-f]{64}")) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "proof rejected");
        }
        try {
            byte[] nonce = HexFormat.of().parseHex(value);
            if (nonce.length != 32) {
                throw new ResponseStatusException(HttpStatus.FORBIDDEN, "proof rejected");
            }
            return nonce;
        } catch (IllegalArgumentException ignored) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "proof rejected");
        }
    }

    static boolean isHighPort(int port) {
        return port >= 49152 && port <= 65535;
    }
}

/** Separate top-level test handler avoids nested-configuration auto-registration. */
@RestController
final class BarHttpE2EProofController {
    private final BarHttpE2EProofTestConfiguration.ProofRunContext runContext;
    private final DataSource dataSource;
    private final IntSupplier actualHttpPort;

    BarHttpE2EProofController(
            BarHttpE2EProofTestConfiguration.ProofRunContext runContext,
            DataSource dataSource,
            IntSupplier actualHttpPort) {
        this.runContext = Objects.requireNonNull(runContext, "runContext");
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
        this.actualHttpPort = Objects.requireNonNull(actualHttpPort, "actualHttpPort");
    }

    @PermitAll
    @GetMapping(value = BarHttpE2EProofTestConfiguration.PROOF_PATH, produces = "application/json")
    public BarHttpE2EProofTestConfiguration.ProofResponse proof(
            @RequestHeader(name = BarHttpE2EProofTestConfiguration.NONCE_HEADER) String nonceHex) {
        byte[] requestNonce = BarHttpE2EProofTestConfiguration.decodeNonce(nonceHex);
        if (!MessageDigest.isEqual(runContext.nonce(), requestNonce)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "proof rejected");
        }

        try {
            int httpPort = actualHttpPort.getAsInt();
            if (!BarHttpE2EProofTestConfiguration.isHighPort(httpPort)) {
                throw new SQLException("proof port rejected");
            }
            BarHttpE2EProofTestConfiguration.InstanceTuple tuple =
                    BarHttpE2EProofTestConfiguration.readInstanceTuple(dataSource);
            String mac = BarHttpE2EProofTestConfiguration.computeMac(
                    runContext.hmacKey(),
                    requestNonce,
                    httpPort,
                    tuple.mysqlPort(),
                    tuple.datadir(),
                    tuple.serverUuid(),
                    tuple.database());
            return new BarHttpE2EProofTestConfiguration.ProofResponse(
                    1,
                    HexFormat.of().formatHex(requestNonce),
                    httpPort,
                    tuple.mysqlPort(),
                    tuple.datadir(),
                    tuple.serverUuid(),
                    tuple.database(),
                    mac);
        } catch (Exception ignored) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "proof unavailable");
        }
    }
}
