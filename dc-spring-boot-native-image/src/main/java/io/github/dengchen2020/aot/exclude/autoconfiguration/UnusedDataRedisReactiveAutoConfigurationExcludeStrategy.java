package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.Collection;
import java.util.List;

/**
 * 内置策略：用户代码未引用响应式 Redis 模板类型时，排除 {@code DataRedisReactiveAutoConfiguration}。
 * <p>该自动配置只提供 {@code reactiveRedisTemplate} 与 {@code reactiveStringRedisTemplate} 两个 bean；
 * 判定依据是用户包（含同包名的业务二方库）字节码中是否引用这些类型（含可注入的接口）。
 * 用户包为空时不做任何判定。</p>
 * <p>排除后 {@code RedisRuntimeHints} 为响应式 Redis 注册的反射类型也一并移除。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
public final class UnusedDataRedisReactiveAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    private static final String AUTO_CONFIGURATION =
            "org.springframework.boot.data.redis.autoconfigure.DataRedisReactiveAutoConfiguration";

    private static final List<String> REACTIVE_REDIS_TYPES = List.of(
            "org.springframework.data.redis.core.ReactiveRedisTemplate",
            "org.springframework.data.redis.core.ReactiveStringRedisTemplate",
            "org.springframework.data.redis.core.ReactiveRedisOperations",
            "org.springframework.data.redis.core.ReactiveStringRedisOperations");

    private static final List<String> PROVIDED_TYPES = List.of(
            "org.springframework.data.redis.core.ReactiveRedisTemplate",
            "org.springframework.data.redis.core.ReactiveStringRedisTemplate");

    /**
     * {@code RedisRuntimeHints} 为响应式 Redis 注册的反射类型，自动配置被排除后一并移除。
     */
    private static final List<String> REMOVED_HINTS = List.of(
            "org.springframework.data.redis.connection.ReactiveRedisConnection",
            "org.springframework.data.redis.connection.ReactiveKeyCommands",
            "org.springframework.data.redis.connection.ReactiveStringCommands",
            "org.springframework.data.redis.connection.ReactiveListCommands",
            "org.springframework.data.redis.connection.ReactiveSetCommands",
            "org.springframework.data.redis.connection.ReactiveZSetCommands",
            "org.springframework.data.redis.connection.ReactiveHashCommands",
            "org.springframework.data.redis.connection.ReactivePubSubCommands",
            "org.springframework.data.redis.connection.ReactiveServerCommands",
            "org.springframework.data.redis.connection.ReactiveStreamCommands",
            "org.springframework.data.redis.connection.ReactiveScriptingCommands",
            "org.springframework.data.redis.connection.ReactiveGeoCommands",
            "org.springframework.data.redis.connection.ReactiveHyperLogLogCommands",
            "org.springframework.data.redis.connection.ReactiveClusterKeyCommands",
            "org.springframework.data.redis.connection.ReactiveClusterStringCommands",
            "org.springframework.data.redis.connection.ReactiveClusterListCommands",
            "org.springframework.data.redis.connection.ReactiveClusterSetCommands",
            "org.springframework.data.redis.connection.ReactiveClusterZSetCommands",
            "org.springframework.data.redis.connection.ReactiveClusterHashCommands",
            "org.springframework.data.redis.connection.ReactiveClusterServerCommands",
            "org.springframework.data.redis.connection.ReactiveClusterStreamCommands",
            "org.springframework.data.redis.connection.ReactiveClusterScriptingCommands",
            "org.springframework.data.redis.connection.ReactiveClusterGeoCommands",
            "org.springframework.data.redis.connection.ReactiveClusterHyperLogLogCommands",
            "org.springframework.data.redis.core.ReactiveRedisOperations",
            "org.springframework.data.redis.connection.ReactiveRedisConnectionFactory",
            "org.springframework.data.redis.core.ReactiveRedisTemplate");

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        if (context.basePackages().isEmpty()) return List.of();
        if (context.isAnyTypeReferenced(REACTIVE_REDIS_TYPES)) return List.of();
        if (!context.isPresent(AUTO_CONFIGURATION)) return List.of();
        return List.of(new AutoConfigurationExclusion(AUTO_CONFIGURATION, PROVIDED_TYPES, REMOVED_HINTS));
    }

}
