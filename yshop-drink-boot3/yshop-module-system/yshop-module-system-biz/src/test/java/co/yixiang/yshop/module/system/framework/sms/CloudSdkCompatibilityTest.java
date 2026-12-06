package co.yixiang.yshop.module.system.framework.sms;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class CloudSdkCompatibilityTest {
    @TempDir Path temporary;

    @Test void aliyunProfileRetainsSyntheticSuccessAndMissingKeyRejection() throws Exception {
        check("aliyun", false); check("aliyun", true);
    }
    @Test void tencentProfileRetainsSyntheticSuccessAndMissingKeyRejection() throws Exception {
        check("tencent", false); check("tencent", true);
    }

    private void check(String sdk, boolean invalid) throws Exception {
        var homeDirectory = Files.createDirectory(temporary.resolve(sdk + invalid));
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx64m", "-Duser.home=" + homeDirectory.resolve("home"), "-cp",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                ProfileProbe.class.getName(), sdk, Boolean.toString(invalid), homeDirectory.toString());
        builder.environment().clear();
        var process = builder.directory(homeDirectory.toFile()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(10, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue(), new String(process.getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            if (process.isAlive()) { process.destroyForcibly(); assertTrue(process.waitFor(5, TimeUnit.SECONDS)); }
        }
    }

    public static class ProfileProbe {
        public static void main(String[] args) throws Exception {
            boolean invalid = Boolean.parseBoolean(args[1]);
            Path root = Path.of(args[2]);
            String value = invalid ? "" : "synthetic-value";
            if ("aliyun".equals(args[0])) {
                Path file = root.resolve("synthetic.ini");
                Files.writeString(file, "[synthetic]\nenable=true\ntype=access_key\naccess_key_id=synthetic-id\naccess_key_secret=" + value + "\n");
                com.aliyuncs.utils.AuthUtils.setEnvironmentCredentialsFile(file.toString());
                com.aliyuncs.utils.AuthUtils.setClientType("synthetic");
                try {
                    var credentials = new com.aliyuncs.auth.ProfileCredentialsProvider().getCredentials();
                    if (invalid || credentials == null || !"synthetic-id".equals(credentials.getAccessKeyId())
                            || !value.equals(credentials.getAccessKeySecret())) throw new AssertionError("profile contract");
                } catch (com.aliyuncs.exceptions.ClientException rejected) {
                    if (!invalid) throw rejected;
                }
            } else {
                String text = "[default]\nsecret_id=synthetic-id\nsecret_key=" + value + "\n";
                // Force the first vendor lookup to a synthetic file, before its /etc fallback.
                Files.writeString(root.resolve("home\\.tencentcloud\\credentials"), text);
                Files.writeString(root.resolve("home\\\\.tencentcloud\\\\credentials"), text);
                Path unix = root.resolve("home/.tencentcloud/credentials");
                Files.createDirectories(unix.getParent()); Files.writeString(unix, text);
                try {
                    var credentials = new com.tencentcloudapi.common.provider.ProfileCredentialsProvider().getCredentials();
                    if (invalid || !"synthetic-id".equals(credentials.getSecretId())
                            || !value.equals(credentials.getSecretKey())) throw new AssertionError("profile contract");
                } catch (com.tencentcloudapi.common.exception.TencentCloudSDKException rejected) {
                    if (!invalid) throw rejected;
                }
            }
        }
    }
}
