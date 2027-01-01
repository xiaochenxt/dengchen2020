package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.aot.BindingCallScanner.Role;
import io.github.dengchen2020.core.aot.BindingCallScanner.Rule;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.util.ClassUtils;

import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * 在 process-aot 中扫描 Redis Pub/Sub 消息模板的 {@code convertAndSend} 调用点，为消息体类型注册绑定反射提示。
 * <p>消息体由 {@code RedisMessageConverters} 的 Jackson 转换器序列化，规则与 Jackson 链路一致：
 * 源类型必须能静态确定，否则构建期直接报错；JDK 与树模型类型直接排除。</p>
 */
@NullMarked
public final class RedisMessagingAotProcessor implements BeanFactoryInitializationAotProcessor {

    static final String LABEL = "RedisMessaging";

    private static final String OPERATIONS = "org/springframework/data/redis/messaging/RedisMessageSendingOperations";
    private static final String TEMPLATE = "org/springframework/data/redis/messaging/RedisMessageSendingTemplate";
    private static final String DESTINATION_RESOLVING =
            "org/springframework/messaging/core/DestinationResolvingMessageSendingOperations";
    private static final String ABSTRACT_TEMPLATE = "org/springframework/messaging/core/AbstractMessageSendingTemplate";
    /**
     * 兼容旧发布入口，该类后续可能移除；规则按 owner 字符串匹配，类不存在时调用点为空、自动失效。
     */
    private static final String PUBLISHER = "io/github/dengchen2020/core/redis/RedisMessagePublisher";

    /** String destination 的重载。 */
    private static final List<Rule> STRING_DESTINATION_RULES = List.of(
            rule("convertAndSend(Ljava/lang/String;Ljava/lang/Object;)", 1),
            rule("convertAndSend(Ljava/lang/String;Ljava/lang/Object;Ljava/util/Map;)", 1),
            rule("convertAndSend(Ljava/lang/String;Ljava/lang/Object;Lorg/springframework/messaging/core/MessagePostProcessor;)", 1),
            rule("convertAndSend(Ljava/lang/String;Ljava/lang/Object;Ljava/util/Map;Lorg/springframework/messaging/core/MessagePostProcessor;)", 1));

    /**
     * 默认 destination 与 D 泛型 destination 的重载，{@code AbstractMessageSendingTemplate} 擦除后 destination 为 Object。
     */
    private static final List<Rule> GENERIC_DESTINATION_RULES = List.of(
            rule("convertAndSend(Ljava/lang/Object;)", 0),
            rule("convertAndSend(Ljava/lang/Object;Ljava/util/Map;)", 0),
            rule("convertAndSend(Ljava/lang/Object;Lorg/springframework/messaging/core/MessagePostProcessor;)", 0),
            rule("convertAndSend(Ljava/lang/Object;Ljava/util/Map;Lorg/springframework/messaging/core/MessagePostProcessor;)", 0),
            rule("convertAndSend(Ljava/lang/Object;Ljava/lang/Object;)", 1),
            rule("convertAndSend(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/Map;)", 1),
            rule("convertAndSend(Ljava/lang/Object;Ljava/lang/Object;Lorg/springframework/messaging/core/MessagePostProcessor;)", 1),
            rule("convertAndSend(Ljava/lang/Object;Ljava/lang/Object;Ljava/util/Map;Lorg/springframework/messaging/core/MessagePostProcessor;)", 1));

    private static final List<Rule> REDIS_RULES = Stream.concat(
            STRING_DESTINATION_RULES.stream(), GENERIC_DESTINATION_RULES.stream()).toList();

    /** {@code RedisMessagePublisher.publish(String, Object)} 默认使用 Json 序列化。 */
    private static final List<Rule> PUBLISHER_RULES = List.of(
            rule("publish(Ljava/lang/String;Ljava/lang/Object;)", 1));

    static final Map<String, List<Rule>> OWNER_RULES = Map.of(
            OPERATIONS, REDIS_RULES,
            TEMPLATE, REDIS_RULES,
            DESTINATION_RESOLVING, STRING_DESTINATION_RULES,
            ABSTRACT_TEMPLATE, GENERIC_DESTINATION_RULES,
            PUBLISHER, PUBLISHER_RULES);

    /**
     * 消息体位置：无 destination 的重载是第 1 个参数，有 destination 的重载是第 2 个参数。
     */
    private static Rule rule(String signature, int index) {
        return new Rule(signature, Map.of(index, Role.OBJECT_SOURCE));
    }

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        if (!ClassUtils.isPresent("org.springframework.data.redis.messaging.RedisMessageSendingOperations", loader)) return null;
        // 消息体由 RedisMessageConverters 的 Jackson 转换器处理
        if (!ClassUtils.isPresent("tools.jackson.databind.util.ClassUtil", loader)) return null;
        var packages = BindingResolver.basePackages(beanFactory);
        if (packages.isEmpty()) return null;
        var calls = BindingCallScanner.scan(loader, packages, OWNER_RULES);
        if (calls.isEmpty()) return null;
        var types = BindingResolver.resolve(calls, loader, LABEL);
        BindingResolver.logResolved(LABEL, packages, calls.size(), types);
        return BindingResolver.contribution(LABEL, types);
    }
}
