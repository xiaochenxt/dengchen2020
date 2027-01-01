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

/**
 * 在 process-aot 中扫描 {@code RabbitDelayTemplate.send} 的调用点，为延迟消息体类型注册绑定反射提示。
 * <p>消息体由本模块 {@code RabbitAutoConfiguration} 注册的 {@code JacksonJsonMessageConverter} 序列化，
 * 规则与 Jackson 链路一致：源类型必须能静态确定，否则构建期直接报错；JDK 与树模型类型直接排除。</p>
 */
@NullMarked
public final class RabbitDelayAotProcessor implements BeanFactoryInitializationAotProcessor {

    static final String LABEL = "RabbitDelay";

    private static final String TEMPLATE = "io/github/dengchen2020/core/amqp/rabbitmq091/RabbitDelayTemplate";

    private static final List<Rule> RULES = List.of(
            rule("send(Ljava/lang/String;Ljava/lang/Object;)", 1),
            rule("send(Ljava/lang/String;Ljava/lang/Object;Ljava/time/Duration;)", 1),
            rule("send(Ljava/lang/String;Ljava/lang/String;Ljava/lang/Object;Ljava/time/Duration;)", 2));

    static final Map<String, List<Rule>> OWNER_RULES = Map.of(TEMPLATE, RULES);

    private static Rule rule(String signature, int index) {
        return new Rule(signature, Map.of(index, Role.OBJECT_SOURCE));
    }

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        if (!ClassUtils.isPresent("org.springframework.amqp.rabbit.core.RabbitTemplate", loader)) return null;
        // 消息体由 RabbitAutoConfiguration 的 JacksonJsonMessageConverter 处理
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
