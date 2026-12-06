package co.yixiang.yshop.framework.datapermission;

import org.apache.ibatis.reflection.DefaultReflectorFactory;
import org.apache.ibatis.scripting.xmltags.XMLLanguageDriver;
import org.apache.ibatis.session.Configuration;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class OgnlHostCompatibilityTest {
    @Test
    void existingMapperExpressionsAndLegacyReflectionApiRemainCompatible() {
        assertEquals(String.class, new DefaultReflectorFactory().findForClass(String.class).getType());
        var source = new XMLLanguageDriver().createSqlSource(new Configuration(),
                "<script>SELECT id FROM synthetic WHERE name = #{name}"
                + "<if test='ids != null and ids.size() > 0'> AND id IN "
                + "<foreach collection='ids' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
                + "</if></script>", Map.class);
        var sql = source.getBoundSql(Map.of("name", "synthetic", "ids", List.of(Long.MIN_VALUE, Long.MAX_VALUE)));
        assertEquals(3, sql.getParameterMappings().size());
        assertTrue(sql.getSql().replaceAll("\\s+", " ").contains("AND id IN"));
        assertTrue(sql.hasAdditionalParameter("__frch_id_0"));
        assertEquals(Long.MIN_VALUE, sql.getAdditionalParameter("__frch_id_0"));
        assertEquals(Long.MAX_VALUE, sql.getAdditionalParameter("__frch_id_1"));
    }

    @Test
    void stricterInvocationRejectsEvenHarmlessReflectionProxy() throws Exception {
        // A harmless String.length proxy tests the added reflection block without commands or file/network effects.
        var harmless = String.class.getMethod("length");
        var proxy = java.lang.reflect.Method.class.getMethod("invoke", Object.class, Object[].class);
        IllegalAccessException rejected = assertThrows(IllegalAccessException.class, () ->
                org.apache.ibatis.ognl.OgnlRuntime.invokeMethod(harmless, proxy,
                        new Object[]{"synthetic", new Object[0]}));
        assertTrue(rejected.getMessage().contains("stricter invocation"), rejected.getMessage());
    }
}
