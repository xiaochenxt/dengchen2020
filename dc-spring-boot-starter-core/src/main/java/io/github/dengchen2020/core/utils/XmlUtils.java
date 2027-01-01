package io.github.dengchen2020.core.utils;

import org.jspecify.annotations.NullMarked;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * xml处理工具类
 * <p>序列化入口统一接收{@link Supplier}，以便 process-aot 从 lambda 的返回类型推断实际类型并注册 Jackson 反射提示，
 * 因此 lambda 必须返回实际类型（如 {@code () -> user}，不要返回 {@code Object}、接口或抽象类），
 * 类型无法静态确定时 process-aot 直接报错。</p>
 * @author xiaochen
 * @since 2022/9/15
 */
@NullMarked
public abstract class XmlUtils {

    private static XmlHelper getXmlHelper() {
        return SpringUtils.applicationContext != null ? SpringUtils.applicationContext.getBean(XmlHelper.class) : XmlHelper.INSTANCE;
    }

    /**
     * 初始化一个{@link ObjectNode}
     *
     * @return {@link ObjectNode}
     */
    public static ObjectNode createObjectNode() {
        return XmlHelper.INSTANCE.createObjectNode();
    }

    /**
     * 初始化一个{@link ArrayNode}
     *
     * @return {@link ArrayNode}
     */
    public static ArrayNode createArrayNode() {
        return XmlHelper.INSTANCE.createArrayNode();
    }

    /**
     * 将xml转换为指定类型的对象
     *
     * @param xml xml
     * @param type   类型
     * @return T 指定类型的对象
     */
    public static <T> T fromXml(String xml, Class<T> type) {
        return getXmlHelper().fromXml(xml, type);
    }

    /**
     * 将xml转换为指定类型的对象
     *
     * @param xml xml
     * @return 指定类型的对象
     */
    public static <T> T fromXml(String xml, TypeReference<T> typeReference) {
        return getXmlHelper().fromXml(xml, typeReference);
    }

    /**
     * 对象转换为xml
     *
     * @param source 源对象提供者，必须返回实际类型
     * @return xml
     */
    public static <T> String toXml(Supplier<T> source) {
        return getXmlHelper().toXml(source);
    }

    /**
     * 对象转换为xml，忽略null属性
     *
     * @param source 源对象提供者，必须返回实际类型
     * @return xml
     */
    public static <T> String toXmlIgnoreNull(Supplier<T> source) {
        return getXmlHelper().toXmlIgnoreNull(source);
    }

    /**
     * 将xml解析为{@link JsonNode}
     *
     * @param xml xml
     * @return {@link JsonNode}
     */
    public static JsonNode readTree(String xml) {
        return getXmlHelper().readTree(xml);
    }

    /**
     * 将ArrayNode转化为Stream
     * @param arrayNode ArrayNode
     * @return {@link Stream}
     */
    public static Stream<JsonNode> toStream(ArrayNode arrayNode){
        return XmlHelper.INSTANCE.toStream(arrayNode);
    }

}
