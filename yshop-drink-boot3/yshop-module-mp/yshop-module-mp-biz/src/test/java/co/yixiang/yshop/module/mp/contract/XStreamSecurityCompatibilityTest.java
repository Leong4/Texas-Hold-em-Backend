package co.yixiang.yshop.module.mp.contract;

import com.thoughtworks.xstream.XStream;
import com.thoughtworks.xstream.io.binary.BinaryStreamDriver;
import com.thoughtworks.xstream.security.InputManipulationException;
import me.chanjar.weixin.mp.bean.message.WxMpXmlMessage;
import me.chanjar.weixin.mp.bean.message.WxMpXmlOutMessage;
import org.junit.jupiter.api.Test;
import java.io.ByteArrayInputStream;
import static org.junit.jupiter.api.Assertions.*;

/** Pure synthetic SDK compatibility; never routes a message or contacts WeChat. */
class XStreamSecurityCompatibilityTest {
    @Test
    void existingSdkReadsTextChineseAndExactMessageId() {
        var message = WxMpXmlMessage.fromXml("<xml><ToUserName><![CDATA[synthetic-service]]></ToUserName>"
                + "<FromUserName><![CDATA[synthetic-user]]></FromUserName><CreateTime>1793923200</CreateTime>"
                + "<MsgType><![CDATA[text]]></MsgType><Content><![CDATA[上水菜单]]></Content>"
                + "<MsgId>9223372036854775807</MsgId></xml>");
        assertEquals("synthetic-service", message.getToUser());
        assertEquals("synthetic-user", message.getFromUser());
        assertEquals("text", message.getMsgType());
        assertEquals("上水菜单", message.getContent());
        assertEquals(Long.MAX_VALUE, message.getMsgId());
    }

    @Test
    void existingSdkWritesReplyWithoutRoutingOrNetwork() {
        var reply = WxMpXmlOutMessage.TEXT().content("河岸相聚 & 菜单")
                .fromUser("synthetic-service").toUser("synthetic-user").build();
        var decoded = WxMpXmlMessage.fromXml(reply.toXml());
        assertEquals("synthetic-service", decoded.getFromUser());
        assertEquals("synthetic-user", decoded.getToUser());
        assertEquals("text", decoded.getMsgType());
        assertEquals("河岸相聚 & 菜单", decoded.getContent());
    }

    @Test
    void standaloneAllowlistRejectsUnlistedSyntheticType() {
        var stream = new XStream(new com.thoughtworks.xstream.io.xml.DomDriver());
        String xml = stream.toXML(new DeniedFixture());
        assertThrows(com.thoughtworks.xstream.security.ForbiddenClassException.class,
                () -> stream.fromXML(xml));
    }

    @Test
    void binaryDictionaryTokenRecursionIsRejectedInsteadOfOverflowingStack() throws Exception {
        var child = new ProcessBuilder(java.nio.file.Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx48m", "-Xss256k", "-cp",
                System.getProperty("surefire.test.class.path", System.getProperty("java.class.path")),
                BinaryProbe.class.getName()).redirectErrorStream(true).start();
        try {
            assertTrue(child.waitFor(10, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(0, child.exitValue(), "binary token stream must be deliberately rejected in bounded child");
            assertEquals("BOUNDED_REJECT", new String(child.getInputStream().readAllBytes(),
                    java.nio.charset.StandardCharsets.UTF_8).trim());
        } finally {
            if (child.isAlive()) {
                child.destroyForcibly();
                assertTrue(child.waitFor(5, java.util.concurrent.TimeUnit.SECONDS));
            }
        }
    }

    public static class DeniedFixture { public String value = "synthetic"; }

    public static class BinaryProbe {
        public static void main(String[] args) {
            // Fixed-size vendor sample, confined to 48MB/256KB child; not the SDK XML driver.
            byte[] bytes = new byte[36000];
            for (int i = 0; i < bytes.length; i += 4) { bytes[i] = 10; bytes[i + 1] = -127; }
            try {
                new XStream(new BinaryStreamDriver()).fromXML(new ByteArrayInputStream(bytes));
                System.exit(43);
            } catch (StackOverflowError overflow) {
                System.exit(42);
            } catch (RuntimeException rejected) {
                for (Throwable cause = rejected; cause != null; cause = cause.getCause()) {
                    if (cause instanceof InputManipulationException) {
                        System.out.println("BOUNDED_REJECT");
                        return;
                    }
                }
                System.exit(44);
            }
        }
    }
}
