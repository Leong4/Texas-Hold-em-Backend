package co.yixiang.yshop.module.system.framework.ssh;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class SshdCompatibilityTest {
    @TempDir Path temporary;
    @Test void hutoolMinaAuthenticatesToPinnedLoopbackPeer() throws Exception { run("normal"); }
    @Test void bothPeersAdvertiseStrictKeyExchangeAfterAuthentication() throws Exception { run("strict"); }

    private void run(String mode) throws Exception {
        var builder = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx64m", "-Duser.home=" + temporary, "-cp",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                LocalPeer.class.getName(), mode);
        builder.environment().clear();
        var process = builder.directory(temporary.toFile()).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(15, TimeUnit.SECONDS));
            assertEquals(0, process.exitValue(), new String(process.getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            if (process.isAlive()) { process.destroyForcibly(); assertTrue(process.waitFor(5, TimeUnit.SECONDS)); }
        }
    }

    public static class LocalPeer {
        public static void main(String[] args) throws Exception {
            var generator = java.security.KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            var key = generator.generateKeyPair();
            try (var server = org.apache.sshd.server.SshServer.setUpDefaultServer()) {
                server.setHost("127.0.0.1"); server.setPort(0);
                server.setKeyPairProvider(org.apache.sshd.common.keyprovider.KeyPairProvider.wrap(key));
                server.setPasswordAuthenticator((user, password, session) ->
                        "synthetic-user".equals(user) && "synthetic-value".equals(password));
                server.start();
                try (var client = org.dromara.hutool.extra.ssh.engine.mina.MinaUtil.openClient()) {
                    client.setServerKeyVerifier((session, remote, actual) ->
                            java.util.Arrays.equals(key.getPublic().getEncoded(), actual.getEncoded()));
                    var connector = org.dromara.hutool.extra.ssh.Connector.of(
                            "127.0.0.1", server.getPort(), "synthetic-user", "synthetic-value", 5000);
                    try (var session = org.dromara.hutool.extra.ssh.engine.mina.MinaUtil.openSession(client, connector)) {
                        if (!session.isAuthenticated()) throw new AssertionError("authentication");
                        if ("strict".equals(args[0])) {
                            var actual = (org.apache.sshd.common.session.helpers.AbstractSession) session;
                            var option = org.apache.sshd.common.kex.KexProposalOption.ALGORITHMS;
                            if (!actual.getServerKexProposals().get(option).contains("kex-strict-s-v00@openssh.com")
                                    || !actual.getClientKexProposals().get(option).contains("kex-strict-c-v00@openssh.com"))
                                throw new AssertionError("strict KEX not advertised by both peers");
                        }
                    }
                }
            }
        }
    }
}
