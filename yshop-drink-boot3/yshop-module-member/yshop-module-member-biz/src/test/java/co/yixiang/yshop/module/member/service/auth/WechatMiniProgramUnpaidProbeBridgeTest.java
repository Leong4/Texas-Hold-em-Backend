package co.yixiang.yshop.module.member.service.auth;

import me.chanjar.weixin.common.error.WxError;
import me.chanjar.weixin.common.error.WxErrorException;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WechatMiniProgramUnpaidProbeBridgeTest {

    private static final String APP_SECRET = "synthetic-app-secret-do-not-forward";
    private static final String LOGIN_CODE = "synthetic-login-code-do-not-forward";
    private static final String OPEN_ID = "synthetic_openid_do_not_print";
    private static final String SESSION_KEY = "synthetic-session-key-do-not-forward";
    private static final String CLOSED_SUMMARY = "status=CLOSED;amount_fen=1;order_id_sha256="
            + "a".repeat(64) + ";out_trade_no_sha256=" + "b".repeat(64);

    @Test
    void explicitFlagIsRequiredBeforeSessionOrProbeCanRun() {
        AtomicBoolean sessionCalled = new AtomicBoolean();
        AtomicBoolean probeCalled = new AtomicBoolean();
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        int exitCode = run(new String[0], "", completeEnvironment(),
                (appId, appSecret, code) -> {
                    sessionCalled.set(true);
                    return new WechatMiniProgramUnpaidProbeBridge.SessionInfo(OPEN_ID, SESSION_KEY);
                },
                (directory, command, environment) -> {
                    probeCalled.set(true);
                    return new WechatMiniProgramUnpaidProbeBridge.ProbeExecution(0, CLOSED_SUMMARY + "\n");
                }, output);

        assertEquals(2, exitCode);
        assertFalse(sessionCalled.get());
        assertFalse(probeCalled.get());
        assertEquals("BLOCKED;reason=EXPLICIT_FLAG_REQUIRED\n", output.toString(StandardCharsets.UTF_8));
    }

    @Test
    void invalidCodeAppIdOrAppSecretNeverStartsTheProbe() {
        AtomicBoolean sessionCalled = new AtomicBoolean();
        AtomicBoolean probeCalled = new AtomicBoolean();
        var sessionExchange = (WechatMiniProgramUnpaidProbeBridge.SessionExchange) (appId, appSecret, code) -> {
            sessionCalled.set(true);
            return new WechatMiniProgramUnpaidProbeBridge.SessionInfo(OPEN_ID, SESSION_KEY);
        };
        var probeRunner = (WechatMiniProgramUnpaidProbeBridge.ProbeRunner) (directory, command, environment) -> {
            probeCalled.set(true);
            return new WechatMiniProgramUnpaidProbeBridge.ProbeExecution(0, CLOSED_SUMMARY + "\n");
        };

        ByteArrayOutputStream emptyCodeOutput = new ByteArrayOutputStream();
        assertEquals(2, run(authorizedArgs(), "\n", completeEnvironment(), sessionExchange, probeRunner,
                emptyCodeOutput));
        assertFalse(sessionCalled.get());
        assertFalse(probeCalled.get());
        assertEquals("BLOCKED;reason=LOGIN_CODE_INVALID\n", emptyCodeOutput.toString(StandardCharsets.UTF_8));

        for (Map.Entry<String, String> invalid : List.of(
                Map.entry("YSHOP_MP_APP_ID", "synthetic-wrong-app-id"),
                Map.entry("YSHOP_MP_APP_SECRET", ""),
                Map.entry("YSHOP_MP_APP_SECRET", WechatMiniProgramUnpaidProbeBridge.FORMAL_APP_ID))) {
            Map<String, String> environment = completeEnvironment();
            environment.put(invalid.getKey(), invalid.getValue());
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            assertEquals(2, run(authorizedArgs(), LOGIN_CODE, environment, sessionExchange, probeRunner, output));
            assertFalse(sessionCalled.get());
            assertFalse(probeCalled.get());
            assertTrue(output.toString(StandardCharsets.UTF_8).startsWith("BLOCKED;reason="));
        }
    }

    @Test
    void wxErrorExceptionEmitsOnlyFixedClassificationAndNumericCode() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AtomicBoolean probeCalled = new AtomicBoolean();
        String errorSentinel = "synthetic-wx-error-message-must-not-print";

        int exitCode = run(authorizedArgs(), LOGIN_CODE, completeEnvironment(),
                (appId, appSecret, code) -> {
                    throw new WxErrorException(new WxError(40029, errorSentinel));
                },
                (directory, command, environment) -> {
                    probeCalled.set(true);
                    return new WechatMiniProgramUnpaidProbeBridge.ProbeExecution(0, CLOSED_SUMMARY + "\n");
                }, output);

        assertEquals(2, exitCode);
        assertFalse(probeCalled.get());
        String rendered = output.toString(StandardCharsets.UTF_8);
        assertEquals("BLOCKED;reason=CODE2SESSION_FAILED;error_code=40029\n", rendered);
        assertFalse(rendered.contains(LOGIN_CODE));
        assertFalse(rendered.contains(APP_SECRET));
        assertFalse(rendered.contains(errorSentinel));
    }

    @Test
    void otherSessionExceptionsDoNotExposeTheirMessagesOrStartTheProbe() {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        AtomicBoolean probeCalled = new AtomicBoolean();
        String exceptionSentinel = "synthetic-session-exception-must-not-print";

        int exitCode = run(authorizedArgs(), LOGIN_CODE, completeEnvironment(),
                (appId, appSecret, code) -> {
                    throw new IllegalStateException(exceptionSentinel);
                },
                (directory, command, environment) -> {
                    probeCalled.set(true);
                    return new WechatMiniProgramUnpaidProbeBridge.ProbeExecution(0, CLOSED_SUMMARY + "\n");
                }, output);

        assertEquals(2, exitCode);
        assertFalse(probeCalled.get());
        String rendered = output.toString(StandardCharsets.UTF_8);
        assertEquals("BLOCKED;reason=SESSION_EXCHANGE_FAILED\n", rendered);
        assertFalse(rendered.contains(LOGIN_CODE));
        assertFalse(rendered.contains(APP_SECRET));
        assertFalse(rendered.contains(exceptionSentinel));
    }

    @Test
    void onlyValidOpenIdAndSessionKeyAllowTheProbeToStart() {
        for (WechatMiniProgramUnpaidProbeBridge.SessionInfo session : List.of(
                new WechatMiniProgramUnpaidProbeBridge.SessionInfo("bad openid", SESSION_KEY),
                new WechatMiniProgramUnpaidProbeBridge.SessionInfo(OPEN_ID, " "))) {
            AtomicBoolean probeCalled = new AtomicBoolean();
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            int exitCode = run(authorizedArgs(), LOGIN_CODE, completeEnvironment(),
                    (appId, appSecret, code) -> session,
                    (directory, command, environment) -> {
                        probeCalled.set(true);
                        return new WechatMiniProgramUnpaidProbeBridge.ProbeExecution(0, CLOSED_SUMMARY + "\n");
                    }, output);

            assertEquals(2, exitCode);
            assertFalse(probeCalled.get());
            assertEquals("BLOCKED;reason=SESSION_RESULT_INVALID\n", output.toString(StandardCharsets.UTF_8));
        }
    }

    @Test
    void successfulSessionForwardsOnlyOpenIdAndAllowlistedEnvironmentToFixedProbeCommand() {
        Map<String, String> environment = completeEnvironment();
        AtomicReference<Path> workingDirectory = new AtomicReference<>();
        AtomicReference<List<String>> command = new AtomicReference<>();
        AtomicReference<Map<String, String>> childEnvironment = new AtomicReference<>();
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        int exitCode = run(authorizedArgs(), LOGIN_CODE, environment,
                (appId, appSecret, code) -> {
                    assertEquals(WechatMiniProgramUnpaidProbeBridge.FORMAL_APP_ID, appId);
                    assertEquals(APP_SECRET, appSecret);
                    assertEquals(LOGIN_CODE, code);
                    return new WechatMiniProgramUnpaidProbeBridge.SessionInfo(OPEN_ID, SESSION_KEY);
                },
                (directory, args, childEnv) -> {
                    workingDirectory.set(directory);
                    command.set(args);
                    childEnvironment.set(childEnv);
                    return new WechatMiniProgramUnpaidProbeBridge.ProbeExecution(0, CLOSED_SUMMARY + "\n");
                }, output);

        assertEquals(0, exitCode);
        assertEquals(WechatMiniProgramUnpaidProbeBridge.REPOSITORY_ROOT, workingDirectory.get());
        assertEquals(List.of(
                "python3",
                WechatMiniProgramUnpaidProbeBridge.PROBE_SCRIPT,
                "--run-one-fen-unpaid-probe",
                "--i-authorize-one-fen-prepay-and-close"), command.get());
        assertFalse(command.get().contains(LOGIN_CODE));

        Set<String> expectedNames = new HashSet<>(WechatMiniProgramUnpaidProbeBridge.PAY_ENV_NAMES);
        expectedNames.add(WechatMiniProgramUnpaidProbeBridge.OPENID_ENV);
        expectedNames.addAll(List.of("HOME", "PATH", "LANG", "LC_ALL", "TMPDIR"));
        assertEquals(expectedNames, childEnvironment.get().keySet());
        assertEquals(OPEN_ID, childEnvironment.get().get(WechatMiniProgramUnpaidProbeBridge.OPENID_ENV));
        assertFalse(childEnvironment.get().containsKey(WechatMiniProgramUnpaidProbeBridge.APP_SECRET_ENV));
        assertFalse(childEnvironment.get().containsKey("UNRELATED_SECRET"));
        assertFalse(childEnvironment.get().containsKey("HTTPS_PROXY"));
        assertFalse(childEnvironment.get().containsValue(LOGIN_CODE));
        assertFalse(childEnvironment.get().containsValue(SESSION_KEY));

        String rendered = output.toString(StandardCharsets.UTF_8);
        assertEquals(CLOSED_SUMMARY + "\n", rendered);
        assertFalse(rendered.contains(LOGIN_CODE));
        assertFalse(rendered.contains(OPEN_ID));
        assertFalse(rendered.contains(SESSION_KEY));
        assertFalse(rendered.contains(APP_SECRET));
        assertFalse(rendered.contains("https://"));
    }

    @Test
    void childFailureOrUnconfirmedOutputCannotReturnPassOrPrintChildOutput() {
        for (WechatMiniProgramUnpaidProbeBridge.ProbeExecution execution : List.of(
                new WechatMiniProgramUnpaidProbeBridge.ProbeExecution(7, CLOSED_SUMMARY + "\n"),
                new WechatMiniProgramUnpaidProbeBridge.ProbeExecution(0, "status=WAIT_FOR_PAY;secret-sentinel\n"))) {
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            int exitCode = run(authorizedArgs(), LOGIN_CODE, completeEnvironment(),
                    (appId, appSecret, code) ->
                            new WechatMiniProgramUnpaidProbeBridge.SessionInfo(OPEN_ID, SESSION_KEY),
                    (directory, command, environment) -> execution,
                    output);

            assertTrue(exitCode != 0);
            String rendered = output.toString(StandardCharsets.UTF_8);
            assertFalse(rendered.contains("status=CLOSED"));
            assertFalse(rendered.contains("secret-sentinel"));
            assertFalse(rendered.contains(LOGIN_CODE));
            assertFalse(rendered.contains(OPEN_ID));
            assertFalse(rendered.contains(SESSION_KEY));
        }
    }

    private static int run(
            String[] args,
            String code,
            Map<String, String> environment,
            WechatMiniProgramUnpaidProbeBridge.SessionExchange sessionExchange,
            WechatMiniProgramUnpaidProbeBridge.ProbeRunner probeRunner,
            ByteArrayOutputStream output) {
        return WechatMiniProgramUnpaidProbeBridge.runAuthorizedProbe(
                args,
                new ByteArrayInputStream(code.getBytes(StandardCharsets.UTF_8)),
                environment,
                sessionExchange,
                probeRunner,
                new PrintStream(output, true, StandardCharsets.UTF_8));
    }

    private static String[] authorizedArgs() {
        return new String[]{WechatMiniProgramUnpaidProbeBridge.AUTHORIZE_FLAG};
    }

    private static Map<String, String> completeEnvironment() {
        Map<String, String> environment = new HashMap<>();
        environment.put("YSHOP_WECHATPAY_V3_ENABLED", "true");
        environment.put(WechatMiniProgramUnpaidProbeBridge.APP_ID_ENV,
                WechatMiniProgramUnpaidProbeBridge.FORMAL_APP_ID);
        environment.put(WechatMiniProgramUnpaidProbeBridge.MERCHANT_ID_ENV,
                WechatMiniProgramUnpaidProbeBridge.EXPECTED_MERCHANT_ID);
        environment.put("YSHOP_WECHATPAY_MERCHANT_SERIAL", "ABCD1234EF");
        environment.put("YSHOP_WECHATPAY_PRIVATE_KEY_PEM",
                "-----BEGIN PRIVATE KEY-----\nSYNTHETIC\n-----END PRIVATE KEY-----");
        environment.put("YSHOP_WECHATPAY_API_V3_KEY", "A".repeat(32));
        environment.put("YSHOP_WECHATPAY_PUBLIC_KEY_ID", "PUB_KEY_ID_" + "0".repeat(32));
        environment.put("YSHOP_WECHATPAY_PUBLIC_KEY_PEM",
                "-----BEGIN PUBLIC KEY-----\nSYNTHETIC\n-----END PUBLIC KEY-----");
        environment.put(WechatMiniProgramUnpaidProbeBridge.APP_SECRET_ENV, APP_SECRET);
        environment.put("HOME", "/synthetic/home");
        environment.put("PATH", "/usr/bin:/bin");
        environment.put("LANG", "C.UTF-8");
        environment.put("LC_ALL", "C.UTF-8");
        environment.put("TMPDIR", "/synthetic/tmp");
        environment.put("UNRELATED_SECRET", "synthetic-unrelated-secret");
        environment.put("HTTPS_PROXY", "synthetic-proxy");
        return environment;
    }
}
