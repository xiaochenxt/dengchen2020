package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 内置策略：用户代码未使用 AMQP 监听注解时，排除 AMQP 相关自动配置。
 * <p>Spring Boot 4.1 与 4.2 的 AMQP 模块结构不同，两套都覆盖：</p>
 * <ul>
 *     <li>4.1 {@code spring-boot-amqp}：{@code RabbitAutoConfiguration} 及 health/metrics，注解 {@code @RabbitListener}</li>
 *     <li>4.2 {@code spring-boot-amqp}：{@code AmqpAutoConfiguration}，注解 {@code @AmqpListener}</li>
 *     <li>4.2 {@code spring-boot-amqp-rabbitmq}：{@code AmqpRabbitAutoConfiguration} 及 health，注解 {@code @RabbitListener}</li>
 *     <li>dc core：{@code io.github.dengchen2020.core.amqp.rabbitmq091.RabbitAutoConfiguration}，与 Boot 的 rabbit 自动配置配套</li>
 * </ul>
 * <p>判定依据是用户包（含同包名的业务二方库）字节码中是否出现上述监听注解，或是否引用了 {@code RabbitDelayTemplate}
 * 这类发送侧类型；用户包为空时不做任何判定。只排除 classpath 上确实存在的自动配置。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
public final class UnusedAmqpAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    private static final List<String> AMQP_ANNOTATIONS = List.of(
            "org.springframework.amqp.client.annotation.AmqpListener",
            "org.springframework.amqp.client.annotation.AmqpListeners",
            "org.springframework.amqp.rabbit.annotation.RabbitListener",
            "org.springframework.amqp.rabbit.annotation.RabbitListeners");

    /** 引用这些类型时说明仍在用发送侧能力，必须保留自动配置 */
    private static final List<String> RETAINED_TYPES = List.of(
            "io.github.dengchen2020.core.amqp.rabbitmq091.RabbitDelayTemplate");

    private static final List<String> CLIENT_TYPES = List.of(
            "org.springframework.amqp.client.AmqpClient",
            "org.springframework.amqp.client.AmqpConnectionFactory",
            "org.springframework.amqp.client.AmqpConnectionDetails",
            "org.springframework.amqp.support.converter.MessageConverter");

    private static final List<String> RABBIT_TYPES = List.of(
            "org.springframework.amqp.rabbit.core.RabbitTemplate",
            "org.springframework.amqp.rabbit.connection.ConnectionFactory",
            "org.springframework.amqp.rabbit.core.RabbitOperations",
            "org.springframework.amqp.core.AmqpAdmin",
            "org.springframework.amqp.support.converter.MessageConverter");

    private static final Map<String, List<String>> AUTO_CONFIGURATIONS = new LinkedHashMap<>();

    static {
        AUTO_CONFIGURATIONS.put("org.springframework.boot.amqp.autoconfigure.AmqpAutoConfiguration", CLIENT_TYPES);
        AUTO_CONFIGURATIONS.put("org.springframework.boot.amqp.autoconfigure.RabbitAutoConfiguration", RABBIT_TYPES);
        AUTO_CONFIGURATIONS.put("org.springframework.boot.amqp.autoconfigure.health.RabbitHealthContributorAutoConfiguration",
                RABBIT_TYPES);
        AUTO_CONFIGURATIONS.put("org.springframework.boot.amqp.autoconfigure.metrics.RabbitMetricsAutoConfiguration",
                RABBIT_TYPES);
        AUTO_CONFIGURATIONS.put("org.springframework.boot.amqp.rabbitmq.autoconfigure.AmqpRabbitAutoConfiguration", RABBIT_TYPES);
        AUTO_CONFIGURATIONS.put(
                "org.springframework.boot.amqp.rabbitmq.autoconfigure.health.AmqpRabbitHealthContributorAutoConfiguration",
                RABBIT_TYPES);
        // dc core 的 rabbit 自动配置提供发送侧基础设施，与 Boot 的 rabbit 自动配置配套，需成对排除
        AUTO_CONFIGURATIONS.put("io.github.dengchen2020.core.amqp.rabbitmq091.RabbitAutoConfiguration", RABBIT_TYPES);
    }

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        if (context.basePackages().isEmpty()) return List.of();
        if (context.isAnyAnnotationUsed(AMQP_ANNOTATIONS)) return List.of();
        if (context.isAnyTypeReferenced(RETAINED_TYPES)) return List.of();
        var exclusions = new ArrayList<AutoConfigurationExclusion>();
        for (var entry : AUTO_CONFIGURATIONS.entrySet()) {
            if (!context.isPresent(entry.getKey())) continue;
            exclusions.add(new AutoConfigurationExclusion(entry.getKey(), entry.getValue()));
        }
        return exclusions;
    }

}
