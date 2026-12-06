package co.yixiang.yshop.framework.mybatis.core.type;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Synthetic MyBatis Plus type-handler constructor and long-value contract. */
class JsonLongSetTypeHandlerContractTest {

    @Test
    void constructorFormsRoundTripLongValuesWithoutNarrowing() throws Exception {
        Field idsField = Holder.class.getDeclaredField("ids");
        JsonLongSetTypeHandler[] handlers = {
                new JsonLongSetTypeHandler(),
                new JsonLongSetTypeHandler(Set.class),
                new JsonLongSetTypeHandler(Set.class, idsField)
        };
        Set<Long> original = new LinkedHashSet<>(List.of(7L, 9_007_199_254_740_991L, Long.MAX_VALUE));

        for (JsonLongSetTypeHandler handler : handlers) {
            Set<?> parsed = assertInstanceOf(Set.class, handler.parse(handler.toJson(original)));
            assertEquals(original, parsed);
            assertTrue(parsed.stream().allMatch(Long.class::isInstance));
        }
    }

    private static final class Holder {
        private Set<Long> ids;
    }
}
