package co.yixiang.yshop.module.mp.contract;

import co.yixiang.yshop.module.mp.dal.dataobject.message.MpMessageDO;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class MpMessageArticleTypeHandlerContractTest {

    @Test
    void classAndFieldConstructorRoundTripsLargeArticleLists() throws Exception {
        Field articlesField = MpMessageDO.class.getDeclaredField("articles");
        MpMessageDO.ArticleTypeHandler handler = new MpMessageDO.ArticleTypeHandler(List.class, articlesField);
        List<MpMessageDO.Article> original = new ArrayList<>();
        for (int index = 0; index < 257; index++) {
            MpMessageDO.Article article = new MpMessageDO.Article();
            article.setTitle("synthetic-title-" + index);
            article.setDescription(index == 0 ? "河岸酒馆合成文章" : "synthetic-description-" + index);
            article.setPicUrl("https://images.example.invalid/" + index + ".jpg");
            article.setUrl("https://articles.example.invalid/" + index);
            original.add(article);
        }

        List<MpMessageDO.Article> parsed = handler.parse(handler.toJson(original));

        assertEquals(original.size(), parsed.size());
        assertEquals(original, parsed);
        assertEquals("河岸酒馆合成文章", parsed.get(0).getDescription());
        assertEquals("synthetic-title-256", parsed.get(parsed.size() - 1).getTitle());
    }
}
