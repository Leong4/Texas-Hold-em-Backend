package co.yixiang.yshop.module.product.service.storeproduct;

import co.yixiang.yshop.module.product.service.storeproduct.dto.FromatDetailDto;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONException;
import com.alibaba.fastjson.parser.ParserConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StoreProductFastjsonParsingTest {

    @Test
    void parsesProductAttributeJsonIntoExistingDto() {
        String json = "{\"attrs\":[{\"value\":\"规格\",\"detail\":[\"小杯\",\"大杯\"]}]}";

        var attrs = JSON.parseObject(json).getJSONArray("attrs")
                .toJavaList(FromatDetailDto.class);

        assertEquals(1, attrs.size());
        assertEquals("规格", attrs.get(0).getValue());
        assertEquals(List.of("小杯", "大杯"), attrs.get(0).getDetail());
    }

    @Test
    void malformedProductJsonIsRejected() {
        assertThrows(JSONException.class, () -> JSON.parseObject("{\"attrs\":["));
    }

    @Test
    void rejectsSpecialTypeNameBeforeTypeResolution() {
        assertThrows(JSONException.class, () -> ParserConfig.getGlobalInstance()
                .checkAutoType("java.lang.String:codex-probe", Object.class, 0));
    }
}
