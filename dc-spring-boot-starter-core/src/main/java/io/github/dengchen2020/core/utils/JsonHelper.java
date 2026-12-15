package io.github.dengchen2020.core.utils;

import com.fasterxml.jackson.annotation.JsonInclude;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.util.StringUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;

/**
 * 简化{@link JsonMapper}常用操作的异常处理
 * <p>序列化入口统一接收{@link Supplier}，以便 process-aot 从 lambda 的返回类型推断实际类型并注册 Jackson 反射提示，
 * 因此 lambda 必须返回实际类型（如 {@code () -> user}，不要返回 {@code Object}、接口或抽象类）。</p>
 * @author xiaochen
 * @since 2025/11/17
 */
@NullMarked
public class JsonHelper {

    private static final JsonMapper defaultJsonMapper = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).findAndAddModules().build();
    public static final JsonHelper INSTANCE = new JsonHelper(defaultJsonMapper);

    private final JsonMapper jsonMapper;
    private final JsonMapper nonNullJsonMapper;

    public static JsonHelper get() {
        return INSTANCE;
    }

    public JsonMapper getMapper() {
        return jsonMapper;
    }

    public JsonMapper getNonNullMapper() {
        return nonNullJsonMapper;
    }

    public JsonHelper(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
        this.nonNullJsonMapper = jsonMapper.rebuild()
                .changeDefaultPropertyInclusion(h ->
                        h.withOverrides(JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, JsonInclude.Include.ALWAYS)))
                .build();
    }

    /**
     * 初始化一个{@link ObjectNode}
     *
     * @return {@link ObjectNode}
     */
    public ObjectNode createObjectNode() {
        return jsonMapper.createObjectNode();
    }

    /**
     * 初始化一个{@link ArrayNode}
     *
     * @return {@link ArrayNode}
     */
    public ArrayNode createArrayNode() {
        return jsonMapper.createArrayNode();
    }

    /**
     * 将对象转换为json
     *
     * @param source 源对象提供者，必须返回实际类型
     * @return json
     */
    public <T> String toJson(Supplier<T> source) {
        var value = source.get();
        try {
            return jsonMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("source：" + value, e);
        }
    }

    /**
     * 将对象转换为json，忽略null属性
     *
     * @param source 源对象提供者，必须返回实际类型
     * @return json
     */
    public <T> String toJsonIgnoreNull(Supplier<T> source) {
        var value = source.get();
        try {
            return nonNullJsonMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("source：" + value, e);
        }
    }

    /**
     * 将对象转换成指定类型的新对象
     *
     * @param source 源对象提供者，必须返回实际类型
     * @param target 类型
     * @return 指定类型的新对象
     */
    public <S, T> T convertValue(Supplier<S> source, Class<T> target) {
        var value = source.get();
        try {
            return jsonMapper.convertValue(value, target);
        } catch (Exception e) {
            throw new IllegalArgumentException("source：" + value + "，target：" + target, e);
        }
    }

    /**
     * 将对象转换成指定类型的新对象
     *
     * @param source 源对象提供者，必须返回实际类型
     * @param target 类型
     * @return 指定类型的新对象
     */
    public <S, T> T convertValue(Supplier<S> source, TypeReference<T> target) {
        var value = source.get();
        try {
            return jsonMapper.convertValue(value, target);
        } catch (Exception e) {
            throw new IllegalArgumentException("source：" + value + "，target：" + target, e);
        }
    }

    /**
     * 将json解析为{@link JsonNode}
     *
     * @param json json
     * @return {@link JsonNode}
     */
    public JsonNode readTree(String json) {
        try {
            return jsonMapper.readTree(json);
        } catch (Exception e) {
            throw new IllegalArgumentException("json：" + json, e);
        }
    }

    /**
     * 将json转换为指定类型的对象
     *
     * @param json json
     * @return 指定类型的对象
     */
    public <T> @Nullable T fromJson(String json, Class<T> type) {
        try {
            return jsonMapper.readValue(json, type);
        } catch (Exception e) {
            throw new IllegalArgumentException("json：" + json + "，type：" + type, e);
        }
    }

    /**
     * 将json转换为指定类型的对象
     *
     * @param json json
     * @return 指定类型的对象
     */
    public <T> @Nullable T fromJson(String json, TypeReference<T> typeReference) {
        try {
            return jsonMapper.readValue(json, typeReference);
        } catch (Exception e) {
            throw new IllegalArgumentException("json：" + json + "，typeReference：" + typeReference, e);
        }
    }

    /**
     * 对象转ObjectNode
     * @param source 源对象提供者，必须返回实际类型
     * @return {@link ObjectNode}
     */
    public <T> @Nullable ObjectNode valueToTree(Supplier<T> source) {
        var value = source.get();
        try {
            return jsonMapper.valueToTree(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("source：" + value, e);
        }
    }

    /**
     * 序列化
     *
     * @param source 源对象提供者，必须返回实际类型
     * @return 字节数组
     */
    public <T> byte[] serialize(Supplier<T> source) {
        var value = source.get();
        try {
            return nonNullJsonMapper.writeValueAsBytes(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("source：" + value + "，type：" + value.getClass(), e);
        }
    }

    /**
     * 反序列化
     *
     * @param data 字节数组
     * @param type 反序列化数据类型
     * @return 对象
     */
    public <T> @Nullable T deserialize(byte[] data, Class<T> type) {
        if (type == byte[].class) return (T) data;
        try {
            return nonNullJsonMapper.readValue(data, type);
        } catch (Exception e) {
            throw new IllegalArgumentException("data：" + new String(data, StandardCharsets.UTF_8) + "，type：" + type, e);
        }
    }

    /**
     * 反序列化
     *
     * @param data 字节数组
     * @param type 反序列化数据类型
     * @return 对象
     */
    public <T> @Nullable T deserialize(byte[] data, TypeReference<T> type) {
        try {
            return nonNullJsonMapper.readValue(data, type);
        } catch (Exception e) {
            throw new IllegalArgumentException("data：" + new String(data, StandardCharsets.UTF_8) + "，type：" + type, e);
        }
    }

    /**
     * 将ArrayNode转化为Stream
     * @param arrayNode ArrayNode
     * @return {@link Stream}
     */
    public Stream<JsonNode> toStream(ArrayNode arrayNode){
        return StreamSupport.stream(arrayNode.spliterator(),false);
    }

    /**
     * 流式校验 是否为合法的 JSON 对象（{...} 格式）或 JSON 数组（[...] 格式）（仅遍历，不构建对象），性能好
     * @param jsonStr 待校验的 JSON 字符串
     * @return 是否为合法 JSON对象或JSON数组
     */
    public boolean isJsonObjectOrArray(String jsonStr) {
        if (!StringUtils.hasText(jsonStr)) return false;
        // 去除首尾空白（避免因空格导致误判）
        var trimmed = jsonStr.trim();
        // 快速前置校验：JSON 必须以 { 或 [ 开头，以 } 或 ] 结尾
        var first = trimmed.charAt(0);
        var last = trimmed.charAt(trimmed.length() - 1);
        if (!(first == '{' || first == '[') || !(last == '}' || last == ']')) return false;
        try (var parser = jsonMapper.createParser(trimmed)) {
            var firstToken = parser.nextToken();
            if (firstToken != JsonToken.START_OBJECT && firstToken != JsonToken.START_ARRAY) return false;
            parser.skipChildren();
            return parser.nextToken() == null;
        } catch (JacksonException e) {
            return false;
        }
    }

    /**
     * 流式校验是否为合法的 JSON 对象（{...} 格式）（仅遍历，不构建对象），性能好
     * @param jsonStr 待校验的 JSON 字符串
     * @return 是否为合法 JSON 对象
     */
    public boolean isJsonObject(String jsonStr) {
        if (!StringUtils.hasText(jsonStr)) return false;
        var trimmed = jsonStr.trim();
        // 前置校验：必须以 { 开头 和 } 结尾
        var first = trimmed.charAt(0);
        var last = trimmed.charAt(trimmed.length() - 1);
        if (first != '{' || last != '}') return false;
        try (var parser = jsonMapper.createParser(trimmed)) {
            // 校验第一个 token 是 OBJECT_START（{）
            var firstToken = parser.nextToken();
            if (firstToken != JsonToken.START_OBJECT) return false;
            parser.skipChildren();
            return parser.nextToken() == null;
        } catch (JacksonException e) {
            return false;
        }
    }

    /**
     * 流式校验是否为合法的 JSON 数组（[...] 格式）（仅遍历，不构建对象），性能好
     * @param jsonStr 待校验的 JSON 字符串
     * @return 是否为合法 JSON 数组
     */
    public boolean isJsonArray(String jsonStr) {
        if (!StringUtils.hasText(jsonStr)) return false;
        var trimmed = jsonStr.trim();
        // 前置校验：必须以 [ 开头 和 ] 结尾
        var first = trimmed.charAt(0);
        var last = trimmed.charAt(trimmed.length() - 1);
        if (first != '[' || last != ']') return false;
        try (var parser = jsonMapper.createParser(trimmed)) {
            // 校验第一个 token 是 ARRAY_START（[）
            var firstToken = parser.nextToken();
            if (firstToken != JsonToken.START_ARRAY) return false;
            parser.skipChildren();
            return parser.nextToken() == null;
        } catch (JacksonException e) {
            return false;
        }
    }

    /**
     * 流式读取并处理json对象数据，处理完后会关闭输入流，适用于总数据量大但单个json对象数据量小的场景
     * @param inputStream 输入流
     * @param objectType 对象的数据类型
     * @param consumer 处理json数据
     */
    public <T> void readStreamHandleObject(InputStream inputStream, Class<T> objectType, Consumer<T> consumer) {
        readStream(inputStream, (parser, token) -> {
            if (token != JsonToken.START_OBJECT) return;
            try {
                consumer.accept(parser.readValueAs(objectType));
            } catch (JacksonException e) {
                throw new IllegalArgumentException("无法将json数据转换为" + objectType, e);
            }
        });
    }

    /**
     * 流式读取并处理json对象数据，处理完后会关闭输入流，适用于总数据量大但单个json对象数据量小的场景
     * @param inputStream 输入流
     * @param objectType 对象的数据类型
     * @param consumer 处理json数据
     */
    public <T> void readStreamHandleObject(InputStream inputStream, TypeReference<T> objectType, Consumer<T> consumer) {
        readStream(inputStream, (parser, token) -> {
            if (token != JsonToken.START_OBJECT) return;
            try {
                consumer.accept(parser.readValueAs(objectType));
            } catch (JacksonException e) {
                throw new IllegalArgumentException("无法将json数据转换为" + objectType, e);
            }
        });
    }

    /**
     * 流式读取并处理json对象数据，处理完后会关闭输入流，适用于总数据量大但单个json对象数据量小的场景
     * @param inputStream 输入流
     * @param consumer 处理json数据
     */
    public void readStreamHandleObject(InputStream inputStream, Consumer<ObjectNode> consumer) {
        readStreamHandleObject(inputStream, ObjectNode.class, consumer);
    }

    /**
     * 流式读取并处理json数据，处理完后会关闭输入流
     * @param inputStream 输入流
     * @param consumer 处理json数据
     * @throws IllegalArgumentException 输入流异常
     */
    public void readStream(InputStream inputStream, BiConsumer<JsonParser, JsonToken> consumer) {
        try (var parser = nonNullJsonMapper.createParser(inputStream)) {
            JsonToken token;
            while ((token = parser.nextToken()) != null) consumer.accept(parser, token);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("输入流错误，可能不是有效的json数据", e);
        }
    }

}
