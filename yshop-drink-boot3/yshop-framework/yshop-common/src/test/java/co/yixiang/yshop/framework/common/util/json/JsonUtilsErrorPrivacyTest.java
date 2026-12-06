package co.yixiang.yshop.framework.common.util.json;

import cn.hutool.json.JSONUtil;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

@ExtendWith(OutputCaptureExtension.class)
class JsonUtilsErrorPrivacyTest {

    private static final String CANARY = "SYNTHETIC_JSON_PRIVACY_CANARY_20261105";

    @Test
    void parseObjectClassFailureDoesNotExposeTextPayload(CapturedOutput output) {
        String payload = objectWithCanary();

        assertPrivateRuntimeFailure(output, payload,
                () -> JsonUtils.parseObject(payload, IntegerField.class));
    }

    @Test
    void parseObjectBytesFailureDoesNotExposeDecodedPayload(CapturedOutput output) {
        String payload = objectWithCanary();

        assertPrivateRuntimeFailure(output, payload,
                () -> JsonUtils.parseObject(payload.getBytes(StandardCharsets.UTF_8), IntegerField.class));
    }

    @Test
    void parseObjectTypeReferenceFailureDoesNotExposeTextPayload(CapturedOutput output) {
        String payload = arrayWithCanary();

        assertPrivateRuntimeFailure(output, payload,
                () -> JsonUtils.parseObject(payload, new TypeReference<List<Integer>>() { }));
    }

    @Test
    void parseObjectTypeFailureDoesNotExposeTextPayload(CapturedOutput output) {
        String payload = objectWithCanary();

        assertPrivateRuntimeFailure(output, payload,
                () -> JsonUtils.parseObject(payload, (Type) IntegerField.class));
    }

    @Test
    void parseObjectPathFailureDoesNotExposeTextPayload(CapturedOutput output) {
        String payload = "{\"payload\":\"" + CANARY + "\"}";

        assertPrivateRuntimeFailure(output, payload,
                () -> JsonUtils.parseObject(payload, "payload", Integer.class));
    }

    @Test
    void parseArrayFailureDoesNotExposeTextPayload(CapturedOutput output) {
        String payload = arrayWithCanary();

        assertPrivateRuntimeFailure(output, payload,
                () -> JsonUtils.parseArray(payload, Integer.class));
    }

    @Test
    void parseArrayPathFailureDoesNotExposeTextPayload(CapturedOutput output) {
        String payload = "{\"payload\":[\"" + CANARY + "\"]}";

        assertPrivateRuntimeFailure(output, payload,
                () -> JsonUtils.parseArray(payload, "payload", Integer.class));
    }

    @Test
    void parseTreeTextFailureDoesNotExposeTextPayload(CapturedOutput output) {
        String payload = "{\"payload\":" + CANARY;

        assertPrivateRuntimeFailure(output, payload, () -> JsonUtils.parseTree(payload));
    }

    @Test
    void parseTreeBytesFailureDoesNotExposeDecodedPayload(CapturedOutput output) {
        String payload = "{\"payload\":" + CANARY;

        assertPrivateRuntimeFailure(output, payload,
                () -> JsonUtils.parseTree(payload.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void hutoolParseObject2FailureDoesNotExposePayload(CapturedOutput output) {
        String payload = "{\"value\":[" + CANARY + "]}";

        RuntimeException original = assertThrows(RuntimeException.class,
                () -> JSONUtil.toBean(payload, IntegerField.class));
        RuntimeException sanitized = assertThrows(RuntimeException.class,
                () -> JsonUtils.parseObject2(payload, IntegerField.class));

        assertEquals(original.getClass(), sanitized.getClass(),
                "Hutool parse failure should retain its recognizable exception category");
        assertNoSensitiveContent(throwableContent(sanitized), payload);
        assertNoSensitiveContent(output.getAll(), payload);
    }

    @Test
    void quietlyParseFailureStillReturnsNullWithoutLoggingPayload(CapturedOutput output) {
        String payload = objectWithCanary();

        assertThat(JsonUtils.parseObjectQuietly(payload, new TypeReference<IntegerField>() { })).isNull();
        assertNoSensitiveContent(output.getAll(), payload);
    }

    @Test
    void quietlyRuntimeFailureRetainsTypeWithoutLeakingPayload(CapturedOutput output) {
        String payload = objectWithCanary();

        RuntimeException original = assertThrows(RuntimeException.class,
                () -> new ObjectMapper().readValue(payload, (TypeReference<IntegerField>) null));
        RuntimeException sanitized = assertThrows(RuntimeException.class,
                () -> JsonUtils.parseObjectQuietly(payload, null));

        assertEquals(original.getClass(), sanitized.getClass(),
                "Quietly runtime failures should retain their recognizable exception category");
        assertNoSensitiveContent(throwableContent(sanitized), payload);
        assertNoSensitiveContent(output.getAll(), payload);
    }

    @Test
    void serializationFailuresDoNotExposeExceptionCauseOrLogContent(CapturedOutput output) {
        assertPrivateRuntimeFailure(output, () -> JsonUtils.toJsonString(new FailingSerializationBean()));
        assertPrivateRuntimeFailure(output, () -> JsonUtils.toJsonByte(new FailingSerializationBean()));
        assertPrivateRuntimeFailure(output, () -> JsonUtils.toJsonPrettyString(new FailingSerializationBean()));
    }

    @Test
    void validJsonResultsRemainUnchanged() {
        String objectJson = "{\"value\":7}";
        String nestedJson = "{\"payload\":{\"value\":11}}";
        String arrayJson = "[{\"value\":1},{\"value\":2}]";
        String nestedArrayJson = "{\"payload\":[{\"value\":3},{\"value\":4}]}";

        assertThat(JsonUtils.parseObject(objectJson, IntegerField.class).value).isEqualTo(7);
        assertThat(JsonUtils.parseObject(objectJson.getBytes(StandardCharsets.UTF_8), IntegerField.class).value)
                .isEqualTo(7);
        IntegerField typeParsed = JsonUtils.<IntegerField>parseObject(objectJson, (Type) IntegerField.class);
        assertThat(typeParsed.value).isEqualTo(7);
        assertThat(JsonUtils.parseObject(objectJson, new TypeReference<Map<String, Integer>>() { }))
                .containsEntry("value", 7);
        assertThat(JsonUtils.parseObject(nestedJson, "payload", IntegerField.class).value).isEqualTo(11);
        assertThat(JsonUtils.parseObject2(objectJson, IntegerField.class).value).isEqualTo(7);
        assertThat(JsonUtils.parseArray(arrayJson, IntegerField.class))
                .extracting(item -> item.value).containsExactly(1, 2);
        assertThat(JsonUtils.parseArray(nestedArrayJson, "payload", IntegerField.class))
                .extracting(item -> item.value).containsExactly(3, 4);
        assertThat(JsonUtils.parseObjectQuietly(objectJson, new TypeReference<IntegerField>() { }).value)
                .isEqualTo(7);
    }

    private static void assertPrivateRuntimeFailure(CapturedOutput output, String payload,
                                                    org.junit.jupiter.api.function.Executable action) {
        RuntimeException failure = assertThrows(RuntimeException.class, action);
        assertNoSensitiveContent(throwableContent(failure), payload);
        assertNoSensitiveContent(output.getAll(), payload);
    }

    private static void assertPrivateRuntimeFailure(CapturedOutput output,
                                                    org.junit.jupiter.api.function.Executable action) {
        RuntimeException failure = assertThrows(RuntimeException.class, action);
        assertNoSensitiveContent(throwableContent(failure), null);
        assertNoSensitiveContent(output.getAll(), null);
    }

    private static String throwableContent(Throwable failure) {
        StringBuilder content = new StringBuilder();
        for (Throwable current = failure; current != null; current = current.getCause()) {
            content.append(current.getClass().getName()).append(' ');
            if (current.getMessage() != null) {
                content.append(current.getMessage()).append(' ');
            }
        }
        return content.toString();
    }

    private static void assertNoSensitiveContent(String content, String payload) {
        assertFalse(content.contains(CANARY), "JSON error output exposed synthetic sensitive content");
        if (payload != null) {
            assertFalse(content.contains(payload), "JSON error output exposed the input payload");
        }
    }

    private static String objectWithCanary() {
        return "{\"value\":\"" + CANARY + "\"}";
    }

    private static String arrayWithCanary() {
        return "[\"" + CANARY + "\"]";
    }

    public static class IntegerField {
        public int value;
    }

    public static class FailingSerializationBean {
        public String getValue() {
            throw new IllegalStateException(CANARY);
        }
    }
}
