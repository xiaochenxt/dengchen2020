package io.github.dengchen2020.aot.exclude;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.MergedAnnotations;
import org.springframework.core.annotation.MergedAnnotations.SearchStrategy;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

import java.lang.reflect.AnnotatedElement;
import java.util.ArrayList;
import java.util.List;

/**
 * 容器中没有任何 bean 使用 {@code @RedisListener} 时，移除 Spring Data Redis 的监听器注解扫描基础设施。
 * <p>移除 {@code RedisListenerBootstrapConfiguration} 配置类自身与其注册的注解处理器、端点注册表，
 * AOT 不再生成它们的注册代码，运行期也不再扫描 {@code @RedisListener}。
 * {@code RedisMessageListenerContainer} 等容器 bean 不受影响，编程式注册的监听器照常工作。</p>
 * <p>判定覆盖容器中所有 bean 定义的类级与方法级注解（含父类与接口默认方法）；bean 类型无法确定时保守保留。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class RedisListenerProcessorExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RedisListenerProcessorExcludeAotProcessor.class);

    /** 容器中无 {@code @RedisListener} 时是否移除监听器注解扫描基础设施。 */
    static final String ENABLED = "dc.aot.auto-exclude.redis-listeners";

    private static final String REDIS_LISTENER = "org.springframework.data.redis.annotation.RedisListener";

    private static final String BOOTSTRAP_CONFIGURATION = "org.springframework.data.redis.config.RedisListenerBootstrapConfiguration";

    private static final String ANNOTATION_PROCESSOR =
            "org.springframework.data.redis.config.internalRedisListenerAnnotationProcessor";

    private static final String ENDPOINT_REGISTRY =
            "org.springframework.data.redis.config.internalRedisListenerEndpointRegistry";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        if (!registry.containsBeanDefinition(ANNOTATION_PROCESSOR)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留 Redis 监听器注解扫描");
        if (beanTypes == null) return null;
        if (beanTypes.stream().anyMatch(RedisListenerProcessorExcludeAotProcessor::usesRedisListener)) return null;
        var removed = removeConfiguration(beanFactory, registry);
        if (registry.containsBeanDefinition(ANNOTATION_PROCESSOR)) {
            registry.removeBeanDefinition(ANNOTATION_PROCESSOR);
            AotBeanSupport.removeDependsOn(beanFactory, ANNOTATION_PROCESSOR);
            removed.add(ANNOTATION_PROCESSOR);
        }
        if (registry.containsBeanDefinition(ENDPOINT_REGISTRY)) {
            registry.removeBeanDefinition(ENDPOINT_REGISTRY);
            AotBeanSupport.removeDependsOn(beanFactory, ENDPOINT_REGISTRY);
            removed.add(ENDPOINT_REGISTRY);
        }
        if (!removed.isEmpty()) log.info("[dc-aot] 容器中无 @RedisListener，已移除监听器注解扫描基础设施：{}", removed);
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * 移除配置类自身与其 {@code @Bean} 方法产生的全部 bean 定义
     */
    private static List<String> removeConfiguration(ConfigurableListableBeanFactory beanFactory,
                                                    BeanDefinitionRegistry registry) {
        // 先收集再移除：工厂方法 bean 的声明类要在配置类 bean 定义还在时解析
        var toRemove = new ArrayList<String>();
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            if (belongsToConfiguration(beanFactory, beanName)) toRemove.add(beanName);
        }
        for (var beanName : toRemove) {
            registry.removeBeanDefinition(beanName);
            AotBeanSupport.removeDependsOn(beanFactory, beanName);
        }
        return toRemove;
    }

    private static boolean belongsToConfiguration(ConfigurableListableBeanFactory beanFactory, String beanName) {
        var definition = beanFactory.getBeanDefinition(beanName);
        if (definition instanceof AbstractBeanDefinition abstractDefinition
                && BOOTSTRAP_CONFIGURATION.equals(abstractDefinition.getBeanClassName())) {
            return true;
        }
        var factoryMethod = AotBeanSupport.factoryMethod(beanFactory, beanName);
        return factoryMethod != null
                && BOOTSTRAP_CONFIGURATION.equals(ClassUtils.getUserClass(factoryMethod.getDeclaringClass()).getName());
    }

    private static boolean usesRedisListener(Class<?> type) {
        for (var current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            if (hasRedisListener(current)) return true;
        }
        for (var anInterface : ClassUtils.getAllInterfacesForClass(type)) {
            if (hasRedisListener(anInterface)) return true;
        }
        for (var method : AotBeanSupport.allMethods(type)) {
            if (hasRedisListener(method)) return true;
        }
        return false;
    }

    /**
     * 按类名匹配，避免为本模块引入 spring-data-redis 依赖
     */
    private static boolean hasRedisListener(AnnotatedElement element) {
        return MergedAnnotations.from(element, SearchStrategy.TYPE_HIERARCHY).stream()
                .anyMatch(annotation -> annotation.getType().getName().equals(REDIS_LISTENER));
    }

}
