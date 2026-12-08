package io.github.dengchen2020.core.aot;

import org.jspecify.annotations.NullMarked;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.util.ClassUtil;

/**
 * 隔离 Jackson 依赖：处理器在确认 classpath 存在 Jackson 后才加载本类，
 * 未引入 Jackson 的项目不会解析到 {@code tools.jackson} 类型。
 */
@NullMarked
final class JacksonJdkTypes {

    private JacksonJdkTypes() {}

    /**
     * 使用 Jackson 自己的 JDK 类型判定（java./javax./jdk./sun./com.sun. 前缀，排除 JDK 代理类）。
     */
    static boolean isJdkClass(Class<?> type) {
        return ClassUtil.isJDKClass(type);
    }

    /**
     * Jackson 的树模型（{@link JsonNode} 及其子类型）由 Jackson 内建处理，不需要绑定反射提示。
     */
    static boolean isNodeClass(Class<?> type) {
        return JsonNode.class.isAssignableFrom(type);
    }

    /**
     * Jackson 内建处理的类型，注册绑定反射提示没有意义。
     */
    static boolean isBuiltIn(Class<?> type) {
        return isJdkClass(type) || isNodeClass(type);
    }
}
