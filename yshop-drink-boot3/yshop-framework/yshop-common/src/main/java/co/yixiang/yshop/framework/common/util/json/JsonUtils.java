package co.yixiang.yshop.framework.common.util.json;

import cn.hutool.core.convert.ConvertException;
import cn.hutool.core.util.ArrayUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONException;
import cn.hutool.json.JSONUtil;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;

/**
 * JSON 工具类
 *
 * @author yshop
 */
@Slf4j
public class JsonUtils {

    private static final String METHOD_TO_JSON_STRING = "toJsonString";
    private static final String METHOD_TO_JSON_BYTE = "toJsonByte";
    private static final String METHOD_TO_JSON_PRETTY_STRING = "toJsonPrettyString";
    private static final String METHOD_PARSE_OBJECT_CLASS = "parseObject(String, Class)";
    private static final String METHOD_PARSE_OBJECT_PATH = "parseObject(String, path, Class)";
    private static final String METHOD_PARSE_OBJECT_TYPE = "parseObject(String, Type)";
    private static final String METHOD_PARSE_OBJECT2 = "parseObject2";
    private static final String METHOD_PARSE_OBJECT_BYTES = "parseObject(byte[], Class)";
    private static final String METHOD_PARSE_OBJECT_TYPE_REFERENCE = "parseObject(String, TypeReference)";
    private static final String METHOD_PARSE_OBJECT_QUIETLY = "parseObjectQuietly";
    private static final String METHOD_PARSE_ARRAY = "parseArray(String, Class)";
    private static final String METHOD_PARSE_ARRAY_PATH = "parseArray(String, path, Class)";
    private static final String METHOD_PARSE_TREE_STRING = "parseTree(String)";
    private static final String METHOD_PARSE_TREE_BYTES = "parseTree(byte[])";

    private static ObjectMapper objectMapper = new ObjectMapper();

    static {
        objectMapper.configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false);
        objectMapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        objectMapper.setSerializationInclusion(JsonInclude.Include.NON_NULL); // 忽略 null 值
        objectMapper.registerModules(new JavaTimeModule()); // 解决 LocalDateTime 的序列化
    }

    /**
     * 初始化 objectMapper 属性
     * <p>
     * 通过这样的方式，使用 Spring 创建的 ObjectMapper Bean
     *
     * @param objectMapper ObjectMapper 对象
     */
    public static void init(ObjectMapper objectMapper) {
        JsonUtils.objectMapper = objectMapper;
    }

    public static String toJsonString(Object object) {
        try {
            return objectMapper.writeValueAsString(object);
        } catch (IOException e) {
            throw serializationFailure(METHOD_TO_JSON_STRING);
        } catch (RuntimeException e) {
            throw serializationFailure(METHOD_TO_JSON_STRING, e);
        }
    }

    public static byte[] toJsonByte(Object object) {
        try {
            return objectMapper.writeValueAsBytes(object);
        } catch (IOException e) {
            throw serializationFailure(METHOD_TO_JSON_BYTE);
        } catch (RuntimeException e) {
            throw serializationFailure(METHOD_TO_JSON_BYTE, e);
        }
    }

    public static String toJsonPrettyString(Object object) {
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(object);
        } catch (IOException e) {
            throw serializationFailure(METHOD_TO_JSON_PRETTY_STRING);
        } catch (RuntimeException e) {
            throw serializationFailure(METHOD_TO_JSON_PRETTY_STRING, e);
        }
    }

    public static <T> T parseObject(String text, Class<T> clazz) {
        if (StrUtil.isEmpty(text)) {
            return null;
        }
        try {
            return objectMapper.readValue(text, clazz);
        } catch (IOException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_CLASS);
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_CLASS, e);
        }
    }

    public static <T> T parseObject(String text, String path, Class<T> clazz) {
        if (StrUtil.isEmpty(text)) {
            return null;
        }
        try {
            JsonNode treeNode = objectMapper.readTree(text);
            JsonNode pathNode = treeNode.path(path);
            return objectMapper.readValue(pathNode.toString(), clazz);
        } catch (IOException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_PATH);
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_PATH, e);
        }
    }

    public static <T> T parseObject(String text, Type type) {
        if (StrUtil.isEmpty(text)) {
            return null;
        }
        try {
            return objectMapper.readValue(text, objectMapper.getTypeFactory().constructType(type));
        } catch (IOException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_TYPE);
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_TYPE, e);
        }
    }

    /**
     * 将字符串解析成指定类型的对象
     * 使用 {@link #parseObject(String, Class)} 时，在@JsonTypeInfo(use = JsonTypeInfo.Id.CLASS) 的场景下，
     * 如果 text 没有 class 属性，则会报错。此时，使用这个方法，可以解决。
     *
     * @param text 字符串
     * @param clazz 类型
     * @return 对象
     */
    public static <T> T parseObject2(String text, Class<T> clazz) {
        if (StrUtil.isEmpty(text)) {
            return null;
        }
        try {
            return JSONUtil.toBean(text, clazz);
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_OBJECT2, e);
        }
    }

    public static <T> T parseObject(byte[] bytes, Class<T> clazz) {
        if (ArrayUtil.isEmpty(bytes)) {
            return null;
        }
        try {
            return objectMapper.readValue(bytes, clazz);
        } catch (IOException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_BYTES);
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_BYTES, e);
        }
    }

    public static <T> T parseObject(String text, TypeReference<T> typeReference) {
        try {
            return objectMapper.readValue(text, typeReference);
        } catch (IOException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_TYPE_REFERENCE);
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_TYPE_REFERENCE, e);
        }
    }

    /**
     * 解析 JSON 字符串成指定类型的对象，如果解析失败，则返回 null
     *
     * @param text 字符串
     * @param typeReference 类型引用
     * @return 指定类型的对象
     */
    public static <T> T parseObjectQuietly(String text, TypeReference<T> typeReference) {
        try {
            return objectMapper.readValue(text, typeReference);
        } catch (IOException e) {
            return null;
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_OBJECT_QUIETLY, e);
        }
    }

    public static <T> List<T> parseArray(String text, Class<T> clazz) {
        if (StrUtil.isEmpty(text)) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(text, objectMapper.getTypeFactory().constructCollectionType(List.class, clazz));
        } catch (IOException e) {
            throw parseFailure(METHOD_PARSE_ARRAY);
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_ARRAY, e);
        }
    }

    public static <T> List<T> parseArray(String text, String path, Class<T> clazz) {
        if (StrUtil.isEmpty(text)) {
            return null;
        }
        try {
            JsonNode treeNode = objectMapper.readTree(text);
            JsonNode pathNode = treeNode.path(path);
            return objectMapper.readValue(pathNode.toString(), objectMapper.getTypeFactory().constructCollectionType(List.class, clazz));
        } catch (IOException e) {
            throw parseFailure(METHOD_PARSE_ARRAY_PATH);
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_ARRAY_PATH, e);
        }
    }

    public static JsonNode parseTree(String text) {
        try {
            return objectMapper.readTree(text);
        } catch (IOException e) {
            throw parseFailure(METHOD_PARSE_TREE_STRING);
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_TREE_STRING, e);
        }
    }

    public static JsonNode parseTree(byte[] text) {
        try {
            return objectMapper.readTree(text);
        } catch (IOException e) {
            throw parseFailure(METHOD_PARSE_TREE_BYTES);
        } catch (RuntimeException e) {
            throw parseFailure(METHOD_PARSE_TREE_BYTES, e);
        }
    }

    private static RuntimeException parseFailure(String method) {
        String message = "JSON parse failed in " + method;
        log.error(message);
        return new RuntimeException(message);
    }

    private static RuntimeException parseFailure(String method, RuntimeException failure) {
        return sanitizedRuntimeFailure("JSON parse failed in " + method, failure);
    }

    private static RuntimeException serializationFailure(String method) {
        String message = "JSON serialization failed in " + method;
        log.error(message);
        return new RuntimeException(message);
    }

    private static RuntimeException serializationFailure(String method, RuntimeException failure) {
        return sanitizedRuntimeFailure("JSON serialization failed in " + method, failure);
    }

    private static RuntimeException sanitizedRuntimeFailure(String message, RuntimeException failure) {
        log.error(message);
        if (failure instanceof JSONException) {
            return new JSONException(message);
        }
        if (failure instanceof ConvertException) {
            return new ConvertException(message);
        }
        if (failure instanceof NumberFormatException) {
            return new NumberFormatException(message);
        }
        if (failure instanceof IllegalArgumentException) {
            return new IllegalArgumentException(message);
        }
        if (failure instanceof NullPointerException) {
            return new NullPointerException(message);
        }
        if (failure instanceof IllegalStateException) {
            return new IllegalStateException(message);
        }
        if (failure instanceof ClassCastException) {
            return new ClassCastException(message);
        }
        if (failure instanceof IndexOutOfBoundsException) {
            return new IndexOutOfBoundsException(message);
        }
        if (failure instanceof UnsupportedOperationException) {
            return new UnsupportedOperationException(message);
        }
        return new RuntimeException(message);
    }

    public static boolean isJson(String text) {
        return JSONUtil.isTypeJSON(text);
    }

}
