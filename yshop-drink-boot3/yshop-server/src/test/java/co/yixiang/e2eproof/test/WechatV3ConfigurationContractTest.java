package co.yixiang.e2eproof.test;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import static org.junit.jupiter.api.Assertions.*;

class WechatV3ConfigurationContractTest {
    private static final String APP_ID = "wx834927bdc3a49fac";
    private static final Path MODULE = Path.of(System.getProperty("user.dir"));
    private static List<Object> documents(String input) {
        LoaderOptions options = new LoaderOptions();
        options.setAllowDuplicateKeys(false);
        List<Object> values = new ArrayList<>();
        new Yaml(new SafeConstructor(options)).loadAll(input).forEach(values::add);
        return values;
    }
    private static Object at(Object value, String... keys) {
        for (String key : keys) value = value instanceof Map<?,?> map ? map.get(key) : null;
        return value;
    }
    private static Object unique(List<Object> docs, String... keys) {
        List<Object> values = docs.stream().map(doc -> at(doc, keys)).filter(java.util.Objects::nonNull).toList();
        assertTrue(values.size() == 1, "configuration path must occur once");
        return values.get(0);
    }
    @Test
    void multiDocumentLocalAndProductionHaveFormalIdentityAndEnvironmentOnlySecrets() throws Exception {
        for (Path path : List.of(MODULE.resolve("src/main/resources/application-local.yaml"), MODULE.resolve("../deploy/application-production.template.yaml"))) {
            List<Object> docs;
            try { docs = documents(Files.readString(path)); }
            catch (RuntimeException ignored) { fail("YAML document rejected without exposing configuration values"); return; }
            assertTrue(("${YSHOP_MP_APP_ID:" + APP_ID + "}").equals(unique(docs,"wx","miniapp","appid")), "formal login AppID default required");
            assertTrue(("${YSHOP_MP_APP_ID:" + APP_ID + "}").equals(unique(docs,"yshop","pay","wechat-v3","app-id")), "formal payment AppID default required");
            assertTrue("${YSHOP_MP_APP_SECRET:}".equals(unique(docs,"wx","miniapp","secret")), "login secret must remain environment-bound");
            for (String field : List.of("merchant-id","merchant-serial-number","private-key-pem","api-v3-key","public-key-id","public-key-pem")) {
                Object value = unique(docs,"yshop","pay","wechat-v3",field);
                assertTrue(value instanceof String && ((String)value).matches("\\$\\{[A-Z_0-9]+:}"), "payment credential must remain environment-bound");
            }
            assertTrue(unique(docs,"yshop","pay","wechat-v3","notify-base-url").toString().contains("https://shangshui.online"), "HTTPS notification base required");
            assertTrue(unique(docs,"yshop","pay","wechat-v3","return-url").toString().contains("https://shangshui.online"), "HTTPS return URL required");
            assertTrue("${YSHOP_WECHATPAY_V3_ENABLED:false}".equals(unique(docs,"yshop","pay","wechat-v3","enabled")), "real channel must not auto-enable");
        }
    }
    @Test
    void parserRejectsDuplicateKeysButAllowsSeparateDocuments() {
        assertThrows(RuntimeException.class, () -> documents("root: 1\nroot: 2\n"));
        assertEquals(2, documents("root: 1\n---\nroot: 2\n").size());
    }
    @Test
    void unusedMissingV2AliasCannotBlockRequiredV3ManifestBindings() throws Exception {
        String manifest = Files.readString(MODULE.resolve("../../envault.toml"));
        assertFalse(Pattern.compile("(?m)^\\s*YSHOP_WECHATPAY_API_V2_KEY\\s*=").matcher(manifest).find(), "unused V2 reservation must not be mandatory");
        for (String alias : List.of("yshop-wxpay-mchid","yshop-wxpay-key","yshop-wxpay-serial","yshop-wxpay-apiv3","yshop-wxpay-pubkey","yshop-wxpay-pubkey-id","yshop-mp-secret"))
            assertTrue(Pattern.compile("(?m)^[A-Z_0-9]+\\s*=\\s*\\\"" + Pattern.quote(alias) + "\\\"\\s*$").matcher(manifest).find(), "required alias binding missing");
    }
}
