package co.yixiang.yshop.framework.xss.core.clean;

import org.jsoup.Jsoup;
import org.jsoup.parser.Parser;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import static org.junit.jupiter.api.Assertions.*;

class JsoupSecurityCompatibilityTest {
    @Test
    void projectCleanerPreservesExistingRichTextAndChineseWithoutNetwork() {
        var clean = new JsoupXssCleaner().clean("<p class='title' style='color:red'>河岸<strong>欢迎</strong></p>"
                + "<img src='data:image/png;base64,c3ludGhldGlj' alt='synthetic'>"
                + "<a href='https://example.invalid/menu' target='_blank'>菜单</a>");
        var body = Jsoup.parseBodyFragment(clean).body();
        assertEquals("河岸欢迎", body.selectFirst("p").text());
        assertEquals("title", body.selectFirst("p").className());
        assertEquals("color:red", body.selectFirst("p").attr("style"));
        assertTrue(body.selectFirst("img").attr("src").startsWith("data:image/png;base64,"));
        assertEquals("https://example.invalid/menu", body.selectFirst("a").attr("href"));
        assertEquals("_blank", body.selectFirst("a").attr("target"));
    }

    @Test
    void projectCleanerRejectsScriptsEventHandlersAndJavascriptLinks() {
        String cleaned = new JsoupXssCleaner().clean("<script>synthetic()</script>"
                + "<img src='javascript:synthetic()' onerror='synthetic()'>"
                + "<a href='javascript:synthetic()' onclick='synthetic()'>菜单</a>");
        var body = Jsoup.parseBodyFragment(cleaned).body();
        assertTrue(body.select("script,[onerror],[onclick]").isEmpty());
        assertFalse(body.selectFirst("img").hasAttr("src"));
        assertFalse(body.selectFirst("a").hasAttr("href"));
        assertEquals("菜单", body.text());
    }

    @Test
    void deepUniqueXmlNamespacesHaveBoundedParserDepth() {
        var xml = new StringBuilder();
        for (int i = 0; i < 600; i++) xml.append("<n xmlns:p").append(i).append("='urn:synthetic:").append(i).append("'>");
        xml.append("synthetic");
        for (int i = 0; i < 600; i++) xml.append("</n>");
        var document = assertTimeoutPreemptively(Duration.ofSeconds(3),
                () -> Jsoup.parse(xml.toString(), "", Parser.xmlParser()));
        int maximumDepth = document.getAllElements().stream().mapToInt(element -> element.parents().size()).max().orElse(0);
        assertTrue(maximumDepth > 100, "fixture must exercise nested namespace parsing");
        assertTrue(maximumDepth <= 512, "the official parser depth limit must bound nested namespace scope");
        assertTrue(document.text().contains("synthetic"));
    }
}
