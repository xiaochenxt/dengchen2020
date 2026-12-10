package io.github.dengchen2020.aot.exclude;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.core.annotation.MergedAnnotations.SearchStrategy;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

import java.lang.reflect.AnnotatedElement;

/**
 * 容器中没有任何 bean 使用 {@code @RateLimit} 时，移除生效的那个 dc-ratelimiter 自动配置。
 * <p>两个自动配置互斥：存在 {@code StringRedisTemplate} bean 时 {@code RedisRateLimiterAutoConfiguration} 生效，
 * 否则 {@code LocalRateLimiterAutoConfiguration} 生效；两者都只注册 MVC 拦截器，移除配置类 bean 定义即可。</p>
 * <p>判定覆盖容器中所有 bean 定义的类级与方法级注解（含父类与接口默认方法）；bean 类型无法确定时保守保留。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class RateLimiterAutoConfigurationExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RateLimiterAutoConfigurationExcludeAotProcessor.class);

    /** 容器中无 {@code @RateLimit} 时是否移除生效的限流自动配置。 */
    static final String ENABLED = "dc.aot.auto-exclude.ratelimiter";

    private static final String RATE_LIMIT = "io.github.dengchen2020.ratelimiter.annotation.RateLimit";

    private static final String STRING_REDIS_TEMPLATE = "org.springframework.data.redis.core.StringRedisTemplate";

    private static final String LOCAL_AUTO_CONFIGURATION =
            "io.github.dengchen2020.ratelimiter.local.LocalRateLimiterAutoConfiguration";

    private static final String REDIS_AUTO_CONFIGURATION =
            "io.github.dengchen2020.ratelimiter.redis.RedisRateLimiterAutoConfiguration";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(LOCAL_AUTO_CONFIGURATION) && !registry.containsBeanDefinition(REDIS_AUTO_CONFIGURATION)) {
            return null;
        }
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留限流自动配置");
        if (beanTypes == null) return null;
        if (beanTypes.stream().anyMatch(RateLimiterAutoConfigurationExcludeAotProcessor::usesRateLimit)) return null;
        var target = hasStringRedisTemplate(beanFactory) ? REDIS_AUTO_CONFIGURATION : LOCAL_AUTO_CONFIGURATION;
        if (!registry.containsBeanDefinition(target)) return null;
        registry.removeBeanDefinition(target);
        AotBeanSupport.removeDependsOn(beanFactory, target);
        log.info("[dc-aot] 容器中无 @RateLimit，已移除限流自动配置：{}", target);
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * @return 容器中是否存在 {@code StringRedisTemplate} bean，类型无法加载时保守视为存在
     */
    private static boolean hasStringRedisTemplate(ConfigurableListableBeanFactory beanFactory) {
        try {
            var type = ClassUtils.forName(STRING_REDIS_TEMPLATE, beanFactory.getBeanClassLoader());
            return beanFactory.getBeanNamesForType(type).length > 0;
        } catch (ClassNotFoundException | LinkageError e) {
            return true;
        }
    }

    private static boolean usesRateLimit(Class<?> type) {
        for (var current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            if (hasRateLimit(current)) return true;
        }
        for (var anInterface : ClassUtils.getAllInterfacesForClass(type)) {
            if (hasRateLimit(anInterface)) return true;
        }
        for (var method : AotBeanSupport.allMethods(type)) {
            if (hasRateLimit(method)) return true;
        }
        return false;
    }

    /**
     * 按类名匹配，避免为本模块引入额外依赖
     */
    private static boolean hasRateLimit(AnnotatedElement element) {
        return MergedAnnotations.from(element, SearchStrategy.TYPE_HIERARCHY).stream()
                .anyMatch(annotation -> annotation.getType().getName().equals(RATE_LIMIT));
    }

}
