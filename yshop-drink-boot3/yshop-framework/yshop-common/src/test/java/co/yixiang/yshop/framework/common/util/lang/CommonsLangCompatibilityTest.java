package co.yixiang.yshop.framework.common.util.lang;

import org.apache.commons.lang3.ClassUtils;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

class CommonsLangCompatibilityTest {

    @Test
    void resolvesRegularClassAndArrayNames() throws ClassNotFoundException {
        assertSame(String.class, ClassUtils.getClass("java.lang.String"));
        assertSame(String[].class, ClassUtils.getClass("java.lang.String[]"));
    }

    @Test
    void rejectsArrayNamesAboveTheJvmDimensionLimit() {
        String className = "java.lang.String" + "[]".repeat(256);

        assertThrows(IllegalArgumentException.class, () -> ClassUtils.getClass(className),
                "array dimensions above the JVM limit must be rejected explicitly");
    }

    @Test
    void rejectsClassNamesLongerThanTheJvmLimit() {
        String className = "x".repeat(65_536);

        assertThrows(IllegalArgumentException.class, () -> ClassUtils.getClass(className),
                "class names longer than the JVM limit must be rejected explicitly");
    }
}
