package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 用户代码没有使用 {@code @EnableRedisRepositories} 时，排除 Spring Data Redis Repository 的
 * {@code DataRedisRepositoriesAutoConfiguration}，并移除 {@code RedisRuntimeHints} 为它注册的反射类型。
 * <p>没有 {@code @EnableRedisRepositories}（含 {@code basePackages} 为空的场景）就不会扫描或创建任何
 * Redis Repository，{@code RedisRepositoryFactoryBean} / {@code RedisQueryCreator} / {@code RedisPartTreeQuery}
 * 以及 KeyValue 仓储体系都不会被用到。判定基于用户包字节码中的注解使用，不依赖运行期实例。</p>
 * <p>KeyValue 通用体系（{@code spring-data-keyvalue}）同时被其它存储模块使用，仅当用户包中不存在直接或间接
 * 继承/实现 {@code KeyValueRepository} 的类时才一并移除其反射提示，存在则保守保留。</p>
 *
 * @author xiaochen
 * @since 2026/12/11
 */
public final class UnusedRedisRepositoriesAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    private static final String ENABLE_REDIS_REPOSITORIES =
            "org.springframework.data.redis.repository.configuration.EnableRedisRepositories";

    private static final String AUTO_CONFIGURATION =
            "org.springframework.boot.data.redis.autoconfigure.DataRedisRepositoriesAutoConfiguration";

    private static final String KEY_VALUE_REPOSITORY =
            "org.springframework.data.keyvalue.repository.KeyValueRepository";

    /**
     * {@code RedisRuntimeHints} 为 Redis Repository 与对象-Hash 映射体系注册的反射类型，自动配置被排除后一并移除。
     * <p>只移除 Redis 专属类型：{@code org.springframework.data.keyvalue.*} 是 spring-data-keyvalue 的通用抽象，
     * 其它存储模块也可能使用，不能按 Redis Repository 的场景裁剪。</p>
     */
    private static final List<String> REMOVED_HINTS = List.of(
            "org.springframework.data.redis.repository.support.RedisRepositoryFactoryBean",
            "org.springframework.data.redis.repository.support.RedisRepositoryFactory",
            "org.springframework.data.redis.repository.query.RedisQueryCreator",
            "org.springframework.data.redis.repository.query.RedisPartTreeQuery",
            "org.springframework.data.redis.core.RedisKeyValueAdapter",
            "org.springframework.data.redis.core.RedisKeyValueTemplate",
            "org.springframework.data.redis.core.convert.KeyspaceConfiguration",
            "org.springframework.data.redis.core.convert.MappingConfiguration",
            "org.springframework.data.redis.core.convert.MappingRedisConverter",
            "org.springframework.data.redis.core.convert.RedisConverter",
            "org.springframework.data.redis.core.convert.RedisCustomConversions",
            "org.springframework.data.redis.core.convert.ReferenceResolver",
            "org.springframework.data.redis.core.convert.ReferenceResolverImpl",
            "org.springframework.data.redis.core.index.ConfigurableIndexDefinitionProvider",
            "org.springframework.data.redis.core.index.IndexConfiguration",
            "org.springframework.data.redis.core.mapping.RedisMappingContext");

    /**
     * {@code spring-data-keyvalue} 通用 KeyValue 仓储体系的反射类型；用户包无 {@code KeyValueRepository}
     * 直接或间接子类型时一并移除。
     */
    private static final List<String> KEY_VALUE_REMOVED_HINTS = List.of(
            "org.springframework.data.keyvalue.annotation.KeySpace",
            "org.springframework.data.keyvalue.core.AbstractKeyValueAdapter",
            "org.springframework.data.keyvalue.core.KeyValueAdapter",
            "org.springframework.data.keyvalue.core.KeyValueOperations",
            "org.springframework.data.keyvalue.core.KeyValueTemplate",
            "org.springframework.data.keyvalue.core.mapping.context.KeyValueMappingContext",
            "org.springframework.data.keyvalue.repository.KeyValueRepository",
            "org.springframework.data.keyvalue.repository.config.QueryCreatorType",
            "org.springframework.data.keyvalue.repository.query.KeyValuePartTreeQuery",
            "org.springframework.data.keyvalue.repository.support.KeyValueRepositoryFactory",
            "org.springframework.data.keyvalue.repository.support.KeyValueRepositoryFactoryBean",
            "org.springframework.data.keyvalue.repository.support.SimpleKeyValueRepository",
            "java.util.Comparators.NaturalOrderComparator",
            "java.util.Comparators.NullComparator");

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        if (context.basePackages().isEmpty()) return List.of();
        if (context.isAnyAnnotationUsed(List.of(ENABLE_REDIS_REPOSITORIES))) return List.of();
        if (!context.isPresent(AUTO_CONFIGURATION)) return List.of();
        var hintTypes = new ArrayList<>(REMOVED_HINTS);
        if (!context.isAnySubtypeOf(KEY_VALUE_REPOSITORY)) {
            hintTypes.addAll(KEY_VALUE_REMOVED_HINTS);
        }
        return List.of(new AutoConfigurationExclusion(AUTO_CONFIGURATION, List.of(), List.copyOf(hintTypes)));
    }

}
