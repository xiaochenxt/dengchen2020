package io.github.dengchen2020.core.utils;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.io.InputStream;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * json处理工具类
 * <p>序列化入口统一接收{@link Supplier}，以便 process-aot 从 lambda 的返回类型推断实际类型并注册 Jackson 反射提示，
 * 因此 lambda 必须返回实际类型（如 {@code () -> user}，不要返回 {@code Object}、接口或抽象类），
 * 类型无法静态确定时 process-aot 直接报错。</p>
 * @author xiaochen
 * @since 2022/9/15
 */
@NullMarked
public abstract class JsonUtils {

    private static JsonHelper getJsonHelper() {
        return SpringUtils.applicationContext != null ? SpringUtils.applicationContext.getBean(JsonHelper.class) : JsonHelper.INSTANCE;
    }

    /**
     * 初始化一个{@link ObjectNode}
     *
     * @return {@link ObjectNode}
     */
    public static ObjectNode createObjectNode() {
        return JsonHelper.INSTANCE.createObjectNode();
    }

    /**
     * 初始化一个{@link ArrayNode}
     *
     * @return {@link ArrayNode}
     */
    public static ArrayNode createArrayNode() {
        return JsonHelper.INSTANCE.createArrayNode();
    }

    /**
     * 将对象转换为json
     *
     * @param source 源对象提供者，必须返回实际类型
     * @return json
     */
    public static <T> String toJson(Supplier<T> source) {
        return getJsonHelper().toJson(source);
    }

    /**
     * 将对象转换为json，忽略null属性
     *
     * @param source 源对象提供者，必须返回实际类型
     * @return json
     */
    public static <T> String toJsonIgnoreNull(Supplier<T> source) {
        return getJsonHelper().toJsonIgnoreNull(source);
    }

    /**
     * 将对象转换成指定类型的新对象
     *
     * @param source 源对象提供者，必须返回实际类型
     * @param target 类型
     * @return 指定类型的新对象
     */
    public static <S, T> T convertValue(Supplier<S> source, Class<T> target) {
        return getJsonHelper().convertValue(source, target);
    }

    /**
     * 将对象转换成指定类型的新对象
     *
     * @param source 源对象提供者，必须返回实际类型
     * @param target 类型
     * @return 指定类型的新对象
     */
    public static <S, T> T convertValue(Supplier<S> source, TypeReference<T> target) {
        return getJsonHelper().convertValue(source, target);
    }

    /**
     * 将json解析为{@link JsonNode}
     *
     * @param json json
     * @return {@link JsonNode}
     */
    public static JsonNode readTree(String json) {
        return getJsonHelper().readTree(json);
    }

    /**
     * 将json转换为指定类型的对象
     *
     * @param json json
     * @return 指定类型的对象
     */
    public static <T> @Nullable T fromJson(String json, Class<T> type) {
        return getJsonHelper().fromJson(json, type);
    }

    /**
     * 将json转换为指定类型的对象
     *
     * @param json json
     * @return 指定类型的对象
     */
    public static <T> @Nullable T fromJson(String json, TypeReference<T> typeReference) {
        return getJsonHelper().fromJson(json, typeReference);
    }

    /**
     * 对象转ObjectNode
     * @param source 源对象提供者，必须返回实际类型
     * @return {@link ObjectNode}
     */
    public static <T> @Nullable ObjectNode valueToTree(Supplier<T> source) {
        return getJsonHelper().valueToTree(source);
    }

    /**
     * 序列化
     *
     * @param source 源对象提供者，必须返回实际类型
     * @return 字节数组
     */
    public static <T> byte[] serialize(Supplier<T> source) {
        return getJsonHelper().serialize(source);
    }

    /**
     * 反序列化
     *
     * @param data 字节数组
     * @param type 反序列化数据类型
     * @return 对象
     */
    public static <T> @Nullable T deserialize(byte[] data, Class<T> type) {
        return getJsonHelper().deserialize(data, type);
    }

    /**
     * 反序列化
     *
     * @param data 字节数组
     * @param type 反序列化数据类型
     * @return 对象
     */
    public static <T> @Nullable T deserialize(byte[] data, TypeReference<T> type) {
        return getJsonHelper().deserialize(data, type);
    }

    /**
     * 将ArrayNode转化为Stream
     * @param arrayNode ArrayNode
     * @return {@link Stream}
     */
    public static Stream<JsonNode> toStream(ArrayNode arrayNode){
        return getJsonHelper().toStream(arrayNode);
    }

    /**
     * 流式校验 JSON 合法性（仅遍历，不构建对象），性能好
     * @param jsonStr 待校验的 JSON 字符串
     * @return 是否为合法 JSON
     */
    public static boolean isJsonObjectOrArray(String jsonStr) {
        return JsonHelper.INSTANCE.isJsonObjectOrArray(jsonStr);
    }

    /**
     * 流式校验是否为合法的 JSON 对象（{...} 格式）（仅遍历，不构建对象），性能好
     * @param jsonStr 待校验的 JSON 字符串
     * @return 是否为合法 JSON 对象
     */
    public static boolean isJsonObject(String jsonStr) {
        return JsonHelper.INSTANCE.isJsonObject(jsonStr);
    }

    /**
     * 流式校验是否为合法的 JSON 数组（[...] 格式）（仅遍历，不构建对象），性能好
     * @param jsonStr 待校验的 JSON 数组字符串
     * @return 是否为合法 JSON 数组
     */
    public static boolean isJsonArray(String jsonStr) {
        return JsonHelper.INSTANCE.isJsonArray(jsonStr);
    }

    /**
     * 流式读取并处理json对象数据，处理完后会关闭输入流，适用于总数据量大但单个json对象数据量小的场景
     * @param inputStream 输入流
     * @param objectType 对象的数据类型
     * @param consumer 处理json数据
     */
    public static <T> void readStreamHandleObject(InputStream inputStream, Class<T> objectType, Consumer<T> consumer) {
        getJsonHelper().readStreamHandleObject(inputStream, objectType, consumer);
    }

    /**
     * 流式读取并处理json对象数据，处理完后会关闭输入流，适用于总数据量大但单个json对象数据量小的场景
     * @param inputStream 输入流
     * @param objectType 对象的数据类型
     * @param consumer 处理json数据
     */
    public static <T> void readStreamHandleObject(InputStream inputStream, TypeReference<T> objectType, Consumer<T> consumer) {
        getJsonHelper().readStreamHandleObject(inputStream, objectType, consumer);
    }

    /**
     * 流式读取并处理json对象数据，处理完后会关闭输入流，适用于总数据量大但单个json对象数据量小的场景
     * @param inputStream 输入流
     * @param consumer 处理json数据
     */
    public static void readStreamHandleObject(InputStream inputStream, Consumer<ObjectNode> consumer) {
        getJsonHelper().readStreamHandleObject(inputStream, consumer);
    }

    /**
     * 流式读取并处理json数据，处理完后会关闭输入流
     * @param inputStream 输入流
     * @param consumer 处理json数据
     */
    public static void readStream(InputStream inputStream, BiConsumer<JsonParser, JsonToken> consumer) {
        getJsonHelper().readStream(inputStream, consumer);
    }

}
