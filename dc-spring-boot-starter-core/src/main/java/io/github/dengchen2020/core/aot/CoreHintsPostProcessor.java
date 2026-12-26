package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.aot.hint.RuntimeHintsPostProcessor;
import io.github.dengchen2020.aot.utils.AotUtils;
import org.springframework.aot.hint.TypeReference;

import java.util.List;
import java.util.Set;

/**
 * 移除用不到的功能的反射提示
 * @author xiaochen
 * @since 2026/12/14
 */
final class CoreHintsPostProcessor implements RuntimeHintsPostProcessor {

    /**
     * RedisTemplate 已统一设置 exposeConnection=true，不再创建 close-suppressing 连接代理，
     * 连接与命令接口没有其他反射入口。
     */
    private static final List<String> REDIS_CONNECTION_HINTS = List.of(
            "org.springframework.data.redis.connection.RedisConnection",
            "org.springframework.data.redis.connection.StringRedisConnection",
            "org.springframework.data.redis.connection.DefaultedRedisConnection",
            "org.springframework.data.redis.connection.DefaultedRedisClusterConnection",
            "org.springframework.data.redis.connection.RedisClusterCommands",
            "org.springframework.data.redis.connection.RedisKeyCommands",
            "org.springframework.data.redis.connection.RedisStringCommands",
            "org.springframework.data.redis.connection.RedisListCommands",
            "org.springframework.data.redis.connection.RedisSetCommands",
            "org.springframework.data.redis.connection.RedisZSetCommands",
            "org.springframework.data.redis.connection.RedisHashCommands",
            "org.springframework.data.redis.connection.RedisTxCommands",
            "org.springframework.data.redis.connection.RedisPubSubCommands",
            "org.springframework.data.redis.connection.RedisConnectionCommands",
            "org.springframework.data.redis.connection.RedisServerCommands",
            "org.springframework.data.redis.connection.RedisStreamCommands",
            "org.springframework.data.redis.connection.RedisScriptingCommands",
            "org.springframework.data.redis.connection.RedisGeoCommands",
            "org.springframework.data.redis.connection.RedisHyperLogLogCommands"
    );

    /**
     * 不使用 Redis Bound API（用户代码引用由 {@link RedisBoundApiAotProcessor} 构建期拦截），
     * Bound 代理及 Bound/Default 操作体系没有反射入口。
     */
    private static final List<String> REDIS_BOUND_HINTS = List.of(
            "org.springframework.data.redis.core.BoundGeoOperations",
            "org.springframework.data.redis.core.BoundHashOperations",
            "org.springframework.data.redis.core.BoundKeyOperations",
            "org.springframework.data.redis.core.BoundListOperations",
            "org.springframework.data.redis.core.BoundSetOperations",
            "org.springframework.data.redis.core.BoundStreamOperations",
            "org.springframework.data.redis.core.BoundValueOperations",
            "org.springframework.data.redis.core.BoundZSetOperations",
            "org.springframework.data.redis.core.BoundOperationsProxyFactory$DefaultBoundKeyOperations",
            "org.springframework.data.redis.core.DefaultGeoOperations",
            "org.springframework.data.redis.core.DefaultHashOperations",
            "org.springframework.data.redis.core.DefaultKeyOperations",
            "org.springframework.data.redis.core.DefaultListOperations",
            "org.springframework.data.redis.core.DefaultSetOperations",
            "org.springframework.data.redis.core.DefaultStreamOperations",
            "org.springframework.data.redis.core.DefaultValueOperations",
            "org.springframework.data.redis.core.DefaultZSetOperations",
            "org.springframework.data.redis.core.GeoOperations",
            "org.springframework.data.redis.core.HashOperations",
            "org.springframework.data.redis.core.ListOperations",
            "org.springframework.data.redis.core.SetOperations",
            "org.springframework.data.redis.core.StreamOperations",
            "org.springframework.data.redis.core.ValueOperations",
            "org.springframework.data.redis.core.ZSetOperations"
    );

    /**
     * 模板与监听容器由 Spring 容器直接创建并静态调用其方法，不通过反射访问成员。
     */
    private static final List<String> REDIS_TEMPLATE_HINTS = List.of(
            "org.springframework.data.redis.core.RedisOperations",
            "org.springframework.data.redis.core.RedisTemplate",
            "org.springframework.data.redis.core.StringRedisTemplate",
            "org.springframework.data.redis.listener.RedisMessageListenerContainer"
    );

    /**
     * RedisTemplate 已统一设置 exposeConnection=true，close-suppressing 连接代理不再创建；
     * 不使用 Redis 事务，连接拆分代理不会创建；不使用 Bound API，Bound 代理不会创建。
     */
    private static final Set<String> REDIS_PROXY_INTERFACES = Set.of(
            "org.springframework.data.redis.connection.RedisConnection",
            "org.springframework.data.redis.connection.DefaultedRedisConnection",
            "org.springframework.data.redis.connection.StringRedisConnection",
            "org.springframework.data.redis.core.RedisConnectionUtils$RedisConnectionProxy",
            "org.springframework.data.redis.core.BoundGeoOperations",
            "org.springframework.data.redis.core.BoundHashOperations",
            "org.springframework.data.redis.core.BoundKeyOperations",
            "org.springframework.data.redis.core.BoundListOperations",
            "org.springframework.data.redis.core.BoundSetOperations",
            "org.springframework.data.redis.core.BoundStreamOperations",
            "org.springframework.data.redis.core.BoundValueOperations",
            "org.springframework.data.redis.core.BoundZSetOperations"
    );

    @Override
    public void postProcess(AotUtils aotUtils) {
        var rawReflectionHints = aotUtils.getRawReflectionHints();
        if (rawReflectionHints != null) {
            var removeList = List.of("org.springframework.http.client.SimpleClientHttpRequestFactory");
            removeList.forEach(c -> rawReflectionHints.remove(TypeReference.of(c)));
            REDIS_CONNECTION_HINTS.forEach(c -> rawReflectionHints.remove(TypeReference.of(c)));
            REDIS_BOUND_HINTS.forEach(c -> rawReflectionHints.remove(TypeReference.of(c)));
            REDIS_TEMPLATE_HINTS.forEach(c -> rawReflectionHints.remove(TypeReference.of(c)));
        }
        var rawJdkProxies = aotUtils.getRawJdkProxies();
        if (!rawJdkProxies.isEmpty()) {
            rawJdkProxies.removeIf(hint -> hint.getProxiedInterfaces().stream()
                    .anyMatch(interfaceRef -> REDIS_PROXY_INTERFACES.contains(interfaceRef.getName())));
        }
    }
}
