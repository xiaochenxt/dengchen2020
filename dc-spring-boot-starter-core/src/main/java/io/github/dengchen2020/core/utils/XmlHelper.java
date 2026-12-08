package io.github.dengchen2020.core.utils;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.stream.StreamSupport;
import org.jspecify.annotations.NullMarked;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.dataformat.xml.XmlMapper;

/**
 * 简化{@link XmlMapper}常用操作的异常处理
 * <p>序列化入口统一接收{@link Supplier}，以便 process-aot 从 lambda 的返回类型推断实际类型并注册 Jackson 反射提示，
 * 因此 lambda 必须返回实际类型（如 {@code () -> user}，不要返回 {@code Object}、接口或抽象类）。</p>
 * @author xiaochen
 * @since 2025/11/17
 */
@NullMarked
public class XmlHelper {

    private static final XmlMapper defaultXmlMapper = XmlMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).findAndAddModules().build();
    public static final XmlHelper INSTANCE = new XmlHelper(defaultXmlMapper);

    private final XmlMapper xmlMapper;
    private final XmlMapper nonNullXmlMapper;

    public static XmlHelper get() {
        return INSTANCE;
    }

    public XmlMapper getMapper() {
        return xmlMapper;
    }

    public XmlMapper getNonNullMapper() {
        return nonNullXmlMapper;
    }

    public XmlHelper(XmlMapper xmlMapper) {
        this.xmlMapper = xmlMapper;
        this.nonNullXmlMapper = xmlMapper.rebuild()
                .changeDefaultPropertyInclusion(h -> h.withOverrides(JsonInclude.Value.ALL_NON_NULL))
                .build();
    }

    /**
     * 初始化一个{@link ObjectNode}
     *
     * @return {@link ObjectNode}
     */
    public ObjectNode createObjectNode() {
        return xmlMapper.createObjectNode();
    }

    /**
     * 初始化一个{@link ArrayNode}
     *
     * @return {@link ArrayNode}
     */
    public ArrayNode createArrayNode() {
        return xmlMapper.createArrayNode();
    }

    /**
     * 将对象转换为xml
     *
     * @param source 源对象提供者，必须返回实际类型
     * @return xml
     */
    public <T> String toXml(Supplier<T> source) {
        var value = source.get();
        try {
            return xmlMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("source：" + value, e);
        }
    }

    /**
     * 将对象转换为xml
     *
     * @param source 源对象提供者，必须返回实际类型
     * @return xml
     */
    public <T> String toXmlIgnoreNull(Supplier<T> source) {
        var value = source.get();
        try {
            return nonNullXmlMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalArgumentException("source：" + value, e);
        }
    }

    /**
     * 将xml解析为{@link JsonNode}
     *
     * @param xml xml
     * @return {@link JsonNode}
     */
    public JsonNode readTree(String xml) {
        try {
            return xmlMapper.readTree(xml);
        } catch (Exception e) {
            throw new IllegalArgumentException("xml：" + xml, e);
        }
    }

    /**
     * 将xml转换为指定类型的对象
     *
     * @param xml xml
     * @return 指定类型的对象
     */
    public <T> T fromXml(String xml, Class<T> type) {
        try {
            return xmlMapper.readValue(xml, type);
        } catch (Exception e) {
            throw new IllegalArgumentException("xml：" + xml + "，type：" + type, e);
        }
    }

    /**
     * 将xml转换为指定类型的对象
     *
     * @param xml xml
     * @return 指定类型的对象
     */
    public <T> T fromXml(String xml, TypeReference<T> typeReference) {
        try {
            return xmlMapper.readValue(xml, typeReference);
        } catch (Exception e) {
            throw new IllegalArgumentException("xml：" + xml + "，typeReference：" + typeReference, e);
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

}
