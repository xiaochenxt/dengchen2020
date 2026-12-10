package io.github.dengchen2020.aot.exclude;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 内置策略：未使用 Spring Cache 注解时，按类型引用排除缓存相关自动配置。
 * <ul>
 *     <li>未使用 Spring Cache 注解且未引用 {@code CacheManager} 之类的类型时，排除 Boot 的 {@code CacheAutoConfiguration}</li>
 *     <li>未使用 Spring Cache 注解且未引用 {@code CacheHelper} 时，排除 dc-cache 模块的自动配置</li>
 * </ul>
 * <p>dc-cache 的 {@code CacheHelper} 不在本模块内，类型名按字符串匹配；用户包为空时不做任何判定。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
public final class UnusedCacheAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    private static final List<String> CACHE_ANNOTATIONS = List.of(
            "org.springframework.cache.annotation.Cacheable",
            "org.springframework.cache.annotation.CacheEvict",
            "org.springframework.cache.annotation.CachePut",
            "org.springframework.cache.annotation.Caching",
            "org.springframework.cache.annotation.CacheConfig");

    private static final List<String> CACHE_MANAGER_TYPES = List.of(
            "org.springframework.cache.CacheManager",
            "org.springframework.cache.Cache",
            "org.springframework.cache.interceptor.CacheResolver",
            "org.springframework.cache.interceptor.KeyGenerator");

    private static final String CACHE_AUTO_CONFIGURATION = "org.springframework.boot.cache.autoconfigure.CacheAutoConfiguration";

    private static final String CAFFEINE_AUTO_CONFIGURATION = "io.github.dengchen2020.cache.caffeine.CaffeineCacheAutoConfiguration";

    private static final String REDIS_AUTO_CONFIGURATION = "io.github.dengchen2020.cache.redis.RedisCacheAutoConfiguration";

    private static final String DC_CACHE_HELPER = "io.github.dengchen2020.cache.CacheHelper";

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        if (context.basePackages().isEmpty()) return List.of();
        var exclusions = new ArrayList<AutoConfigurationExclusion>();
        if (context.isAnyAnnotationUsed(CACHE_ANNOTATIONS)) return exclusions;
        var cacheManagerTypes = List.of("org.springframework.cache.CacheManager", "org.springframework.cache.Cache");
        if (!context.isAnyTypeReferenced(CACHE_MANAGER_TYPES) && context.isPresent(CACHE_AUTO_CONFIGURATION)) {
            exclusions.add(new AutoConfigurationExclusion(CACHE_AUTO_CONFIGURATION, cacheManagerTypes));
        }
        if (!context.isAnyTypeReferenced(List.of(DC_CACHE_HELPER))) {
            var dcCacheTypes = List.of(DC_CACHE_HELPER, "org.springframework.cache.CacheManager");
            if (context.isPresent(CAFFEINE_AUTO_CONFIGURATION)) {
                exclusions.add(new AutoConfigurationExclusion(CAFFEINE_AUTO_CONFIGURATION, dcCacheTypes));
            }
            if (context.isPresent(REDIS_AUTO_CONFIGURATION)) {
                exclusions.add(new AutoConfigurationExclusion(REDIS_AUTO_CONFIGURATION, dcCacheTypes));
            }
        }
        return exclusions;
    }

}
