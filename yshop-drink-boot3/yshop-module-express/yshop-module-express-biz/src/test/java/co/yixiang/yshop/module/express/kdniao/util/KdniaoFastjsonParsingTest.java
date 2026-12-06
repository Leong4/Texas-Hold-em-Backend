package co.yixiang.yshop.module.express.kdniao.util;

import co.yixiang.yshop.module.express.kdniao.model.vo.KdniaoApiVO;
import com.alibaba.fastjson.JSON;
import com.alibaba.fastjson.JSONException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class KdniaoFastjsonParsingTest {

    @Test
    void parsesCourierResponseIntoExistingNestedDto() {
        String json = "{\"State\":2,\"LogisticCode\":\"TEST-001\",\"Traces\":["
                + "{\"Action\":2,\"AcceptStation\":\"运输中\",\"AcceptTime\":\"2026-11-04 10:00:00\"}]}";

        KdniaoApiVO response = JSON.parseObject(json, KdniaoApiVO.class);

        assertEquals(2, response.getState());
        assertEquals("TEST-001", response.getLogisticCode());
        assertEquals(1, response.getTraces().size());
        assertEquals(2, response.getTraces().get(0).getAction());
        assertEquals("运输中", response.getTraces().get(0).getAcceptStation());
    }

    @Test
    void malformedCourierResponseIsRejected() {
        assertThrows(JSONException.class,
                () -> JSON.parseObject("{\"State\":2,\"Traces\":[", KdniaoApiVO.class));
    }
}
