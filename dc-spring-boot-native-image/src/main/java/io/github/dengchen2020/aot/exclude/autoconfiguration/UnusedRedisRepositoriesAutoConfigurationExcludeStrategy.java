package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.Collection;
import java.util.List;

/**
 * 用户代码没有使用 {@code @EnableRedisRepositories} 时，排除 Spring Data Redis Repository 的
 * {@code DataRedisRepositoriesAutoConfiguration}，并移除 {@code RedisRuntimeHints} 为它注册的反射类型。
 * <p>没有 {@code @EnableRedisRepositories}（含 {@code basePackages} 为空的场景）就不会扫描或创建任何
 * Redis Repository，{@code RedisRepositoryFactoryBean} / {@code RedisQueryCreator} / {@code RedisPartTreeQuery}
 * 以及 KeyValue 仓储体系都不会被用到。判定基于用户包字节码中的注解使用，不依赖运行期实例。</p>
 *
 * @author xiaochen
 * @since 2026/12/11
 */
public final class UnusedRedisRepositoriesAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    private static final String ENABLE_REDIS_REPOSITORIES =
            "org.springframework.data.redis.repository.configuration.EnableRedisRepositories";

    private static final String AUTO_CONFIGURATION =
            "org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration";

    /**
     * {@code RedisRuntimeHints} 为 Redis Repository 注册的反射类型，自动配置被排除后一并移除。
     * <p>只移除 Redis 专属类型：{@code org.springframework.data.keyvalue.*} 是 spring-data-keyvalue 的通用抽象，
     * 其它存储模块也可能使用，不能按 Redis Repository 的场景裁剪。</p>
     */
    private static final List<String> REMOVED_HINTS = List.of(
            "org.springframework.data.redis.repository.support.RedisRepositoryFactoryBean",
            "org.springframework.data.redis.repository.support.RedisRepositoryFactory",
            "org.springframework.data.redis.repository.query.RedisQueryCreator",
            "org.springframework.data.redis.repository.query.RedisPartTreeQuery",
            "org.springframework.data.redis.core.RedisKeyValueAdapter",
            "org.springframework.data.redis.core.RedisKeyValueTemplate");

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        if (context.basePackages().isEmpty()) return List.of();
        if (context.isAnyAnnotationUsed(List.of(ENABLE_REDIS_REPOSITORIES))) return List.of();
        if (!context.isPresent(AUTO_CONFIGURATION)) return List.of();
        return List.of(new AutoConfigurationExclusion(AUTO_CONFIGURATION, List.of(), REMOVED_HINTS));
    }

}
