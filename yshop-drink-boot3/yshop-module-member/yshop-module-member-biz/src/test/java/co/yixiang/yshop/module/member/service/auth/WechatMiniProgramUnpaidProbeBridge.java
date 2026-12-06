package co.yixiang.yshop.module.member.service.auth;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import cn.binarywang.wx.miniapp.api.impl.WxMaServiceImpl;
import cn.binarywang.wx.miniapp.bean.WxMaJscode2SessionResult;
import cn.binarywang.wx.miniapp.config.impl.WxMaDefaultConfigImpl;
import me.chanjar.weixin.common.error.WxErrorException;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/** Local, test-scoped bridge from a formal mini-program login code to the unpaid probe. */
public final class WechatMiniProgramUnpaidProbeBridge {

    static final String AUTHORIZE_FLAG = "--run-one-fen-unpaid-probe-and-close";
    static final String FORMAL_APP_ID = "wx834927bdc3a49fac";
    static final String EXPECTED_MERCHANT_ID = "1752235230";
    static final String APP_ID_ENV = "YSHOP_MP_APP_ID";
    static final String MERCHANT_ID_ENV = "YSHOP_WECHATPAY_MERCHANT_ID";
    static final String APP_SECRET_ENV = "YSHOP_MP_APP_SECRET";
    static final String OPENID_ENV = "WECHAT_V3_PROBE_OPENID";
    static final Path REPOSITORY_ROOT = Path.of("/Users/fuzhenjie/Desktop/Desktop/Zcode/yshop-drink");
    static final String PROBE_SCRIPT = "scripts/wechat_v3_unpaid_probe.py";

    static final List<String> PAY_ENV_NAMES = List.of(
            "YSHOP_WECHATPAY_V3_ENABLED",
            APP_ID_ENV,
            MERCHANT_ID_ENV,
            "YSHOP_WECHATPAY_MERCHANT_SERIAL",
            "YSHOP_WECHATPAY_PRIVATE_KEY_PEM",
            "YSHOP_WECHATPAY_API_V3_KEY",
            "YSHOP_WECHATPAY_PUBLIC_KEY_ID",
            "YSHOP_WECHATPAY_PUBLIC_KEY_PEM");
    private static final List<String> RUNTIME_ENV_NAMES = List.of(
            "HOME", "PATH", "LANG", "LC_ALL", "TMPDIR");
    private static final Pattern OPENID_FORMAT = Pattern.compile("[A-Za-z0-9_-]{1,128}");
    private static final Pattern CLOSED_SUMMARY = Pattern.compile(
            "status=CLOSED;amount_fen=1;order_id_sha256=[a-f0-9]{64};out_trade_no_sha256=[a-f0-9]{64}");
    private static final int MAX_CODE_LENGTH = 1024;
    private static final int MAX_PROBE_OUTPUT_BYTES = 4096;

    private WechatMiniProgramUnpaidProbeBridge() {
    }

    public static void main(String[] args) {
        int exitCode = runAuthorizedProbe(
                args,
                System.in,
                System.getenv(),
                WechatMiniProgramUnpaidProbeBridge::exchangeSession,
                WechatMiniProgramUnpaidProbeBridge::runProbeProcess,
                System.out);
        System.exit(exitCode);
    }

    static int runAuthorizedProbe(
            String[] args,
            InputStream input,
            Map<String, String> environment,
            SessionExchange sessionExchange,
            ProbeRunner probeRunner,
            PrintStream output) {
        if (output == null) {
            return 2;
        }
        if (args == null || args.length != 1 || !AUTHORIZE_FLAG.equals(args[0])) {
            return blocked(output, "EXPLICIT_FLAG_REQUIRED");
        }
        if (input == null || environment == null || sessionExchange == null || probeRunner == null) {
            return blocked(output, "INPUT_UNAVAILABLE");
        }

        String code = readCode(input);
        if (!isUsableCode(code)) {
            return blocked(output, "LOGIN_CODE_INVALID");
        }
        if (!Files.isDirectory(REPOSITORY_ROOT)
                || !Files.isRegularFile(REPOSITORY_ROOT.resolve(PROBE_SCRIPT))) {
            return blocked(output, "PROBE_REPOSITORY_UNAVAILABLE");
        }
        if (!FORMAL_APP_ID.equals(environment.get(APP_ID_ENV))) {
            return blocked(output, "FORMAL_APP_ID_MISMATCH");
        }
        if (!EXPECTED_MERCHANT_ID.equals(environment.get(MERCHANT_ID_ENV))) {
            return blocked(output, "MERCHANT_ID_MISMATCH");
        }
        String appSecret = environment.get(APP_SECRET_ENV);
        if (appSecret == null || appSecret.isBlank() || !appSecret.equals(appSecret.trim())
                || FORMAL_APP_ID.equals(appSecret)) {
            return blocked(output, "APP_SECRET_INVALID");
        }
        for (String name : PAY_ENV_NAMES) {
            String value = environment.get(name);
            if (value == null || value.isBlank()) {
                return blocked(output, "PAYMENT_ENVIRONMENT_INCOMPLETE");
            }
        }
        if (!"true".equalsIgnoreCase(environment.get("YSHOP_WECHATPAY_V3_ENABLED").trim())) {
            return blocked(output, "PAYMENT_PROBE_DISABLED");
        }
        if (isBlank(environment.get("HOME")) || isBlank(environment.get("PATH"))) {
            return blocked(output, "PROCESS_ENVIRONMENT_INCOMPLETE");
        }

        SessionInfo session;
        try {
            session = sessionExchange.exchange(FORMAL_APP_ID, appSecret, code);
        } catch (WxErrorException failure) {
            return blocked(output, "CODE2SESSION_FAILED", safeErrorCode(failure));
        } catch (Exception ignored) {
            return blocked(output, "SESSION_EXCHANGE_FAILED");
        }
        if (session == null || session.openId() == null
                || !OPENID_FORMAT.matcher(session.openId()).matches()
                || isBlank(session.sessionKey())) {
            return blocked(output, "SESSION_RESULT_INVALID");
        }

        Map<String, String> childEnvironment = childEnvironment(environment, session.openId());
        List<String> command = List.of(
                "python3",
                PROBE_SCRIPT,
                "--run-one-fen-unpaid-probe",
                "--i-authorize-one-fen-prepay-and-close");
        ProbeExecution execution;
        try {
            execution = probeRunner.run(REPOSITORY_ROOT, command, childEnvironment);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return blocked(output, "PROBE_INTERRUPTED");
        } catch (Exception ignored) {
            return blocked(output, "PROBE_FAILED");
        }
        if (execution == null || execution.exitCode() != 0) {
            return blocked(output, "PROBE_FAILED");
        }
        String summary = closedSummary(execution.stdout());
        if (summary == null) {
            return blocked(output, "PROBE_RESULT_UNCONFIRMED");
        }
        output.println(summary);
        return 0;
    }

    private static SessionInfo exchangeSession(String appId, String appSecret, String code)
            throws WxErrorException {
        silenceSdkLogging();
        WxMaDefaultConfigImpl config = new WxMaDefaultConfigImpl();
        config.setAppid(appId);
        config.setSecret(appSecret);
        config.setMaxRetryTimes(0);

        WxMaServiceImpl service = new WxMaServiceImpl();
        service.setWxMaConfig(config);
        WxMaJscode2SessionResult result = service.getUserService().getSessionInfo(code);
        if (result == null) {
            return null;
        }
        return new SessionInfo(result.getOpenid(), result.getSessionKey());
    }

    private static ProbeExecution runProbeProcess(
            Path workingDirectory,
            List<String> command,
            Map<String, String> childEnvironment) throws IOException, InterruptedException {
        if (!REPOSITORY_ROOT.equals(workingDirectory)) {
            throw new IOException();
        }
        ProcessBuilder processBuilder = new ProcessBuilder(command);
        processBuilder.directory(REPOSITORY_ROOT.toFile());
        processBuilder.redirectError(ProcessBuilder.Redirect.DISCARD);
        Map<String, String> processEnvironment = processBuilder.environment();
        processEnvironment.clear();
        processEnvironment.putAll(childEnvironment);

        Process process = processBuilder.start();
        try {
            try (OutputStream processInput = process.getOutputStream()) {
                processInput.flush();
            }
            byte[] captured;
            boolean overflow;
            try (InputStream processOutput = process.getInputStream()) {
                captured = processOutput.readNBytes(MAX_PROBE_OUTPUT_BYTES + 1);
                overflow = captured.length > MAX_PROBE_OUTPUT_BYTES;
                if (overflow) {
                    processOutput.transferTo(OutputStream.nullOutputStream());
                }
            }
            int exitCode = process.waitFor();
            String stdout = overflow ? "" : new String(captured, StandardCharsets.UTF_8);
            return new ProbeExecution(exitCode, stdout);
        } catch (IOException | InterruptedException failure) {
            process.destroyForcibly();
            throw failure;
        }
    }

    private static Map<String, String> childEnvironment(Map<String, String> environment, String openId) {
        Map<String, String> child = new LinkedHashMap<>();
        for (String name : PAY_ENV_NAMES) {
            child.put(name, environment.get(name));
        }
        child.put(OPENID_ENV, openId);
        for (String name : RUNTIME_ENV_NAMES) {
            String value = environment.get(name);
            if (value != null && !value.isBlank()) {
                child.put(name, value);
            }
        }
        return Collections.unmodifiableMap(child);
    }

    private static String readCode(InputStream input) {
        try {
            return new BufferedReader(new InputStreamReader(input, StandardCharsets.UTF_8)).readLine();
        } catch (IOException ignored) {
            return null;
        }
    }

    private static boolean isUsableCode(String code) {
        return code != null && !code.isBlank() && code.length() <= MAX_CODE_LENGTH
                && code.equals(code.trim()) && code.chars().noneMatch(Character::isISOControl);
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private static String closedSummary(String stdout) {
        if (stdout == null) {
            return null;
        }
        String summary = stdout.endsWith("\n") ? stdout.substring(0, stdout.length() - 1) : stdout;
        return CLOSED_SUMMARY.matcher(summary).matches() ? summary : null;
    }

    private static Integer safeErrorCode(WxErrorException failure) {
        try {
            int errorCode = failure.getError() == null ? -1 : failure.getError().getErrorCode();
            return errorCode >= 0 ? errorCode : null;
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static int blocked(PrintStream output, String reason) {
        output.println("BLOCKED;reason=" + reason);
        return 2;
    }

    private static int blocked(PrintStream output, String reason, Integer errorCode) {
        if (errorCode == null) {
            return blocked(output, reason);
        }
        output.println("BLOCKED;reason=" + reason + ";error_code=" + errorCode);
        return 2;
    }

    private static void silenceSdkLogging() {
        if (LoggerFactory.getILoggerFactory() instanceof LoggerContext context) {
            context.getLogger("cn.binarywang.wx").setLevel(Level.OFF);
            context.getLogger("me.chanjar.weixin").setLevel(Level.OFF);
        }
    }

    @FunctionalInterface
    interface SessionExchange {
        SessionInfo exchange(String appId, String appSecret, String code) throws Exception;
    }

    @FunctionalInterface
    interface ProbeRunner {
        ProbeExecution run(Path workingDirectory, List<String> command, Map<String, String> childEnvironment)
                throws Exception;
    }

    record SessionInfo(String openId, String sessionKey) {
    }

    record ProbeExecution(int exitCode, String stdout) {
    }
}
