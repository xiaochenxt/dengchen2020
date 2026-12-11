package io.github.dengchen2020.aot.exclude;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.core.MethodIntrospector;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.annotation.RedisListener;
import org.springframework.data.redis.annotation.RedisListeners;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 按 {@code @RedisListener} 用量裁剪 Spring Data Redis 的监听器注解基础设施：
 * 没有任何 bean 使用该注解时，移除 {@code RedisListenerBootstrapConfiguration} 及其注解处理器、端点注册表。
 * <p>判定覆盖容器中所有 bean 定义的方法（含父类与接口默认方法）；bean 类型无法确定时保守保留原处理器。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class RedisListenerProcessorExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RedisListenerProcessorExcludeAotProcessor.class);

    /** 容器中无 {@code @RedisListener} 时是否移除监听器注解扫描基础设施。 */
    static final String ENABLED = "dc.aot.auto-exclude.redis-listeners";

    private static final String ANNOTATION_PROCESSOR =
            "org.springframework.data.redis.config.internalRedisListenerAnnotationProcessor";

    private static final String ENDPOINT_REGISTRY =
            "org.springframework.data.redis.config.internalRedisListenerEndpointRegistry";

    private static final String BOOTSTRAP_CONFIGURATION =
            "org.springframework.data.redis.config.RedisListenerBootstrapConfiguration";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(ANNOTATION_PROCESSOR)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var listenerCount = countListeners(beanFactory);
        if (listenerCount < 0) return null;
        if (listenerCount == 0) {
            var removed = removeConfiguration(beanFactory, registry);
            removeBeanDefinition(beanFactory, registry, ANNOTATION_PROCESSOR, removed);
            removeBeanDefinition(beanFactory, registry, ENDPOINT_REGISTRY, removed);
            if (!removed.isEmpty()) log.info("[dc-aot] 容器中无 @RedisListener，已移除监听器注解扫描基础设施：{}", removed);
            return null;
        }
        log.info("[dc-aot] @RedisListener 方法 {} 个，保留原有运行期扫描", listenerCount);
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * @return 带 {@code @RedisListener} 的方法数；任一 bean 类型无法确定时返回 -1 表示保守保留
     */
    private static int countListeners(ConfigurableListableBeanFactory beanFactory) {
        var count = 0;
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            Class<?> type;
            try {
                type = AotBeanSupport.resolveType(beanFactory, beanName);
            } catch (RuntimeException e) {
                log.debug("[dc-aot] 无法确定 bean 类型，保留 Redis 监听器注解扫描：{}", beanName, e);
                return -1;
            }
            if (type == null) continue;
            // 必须用 Class 重载：ultimateTargetClass(Object) 走 instance.getClass()，传入 Class 会得到 java.lang.Class
            var targetClass = ClassUtils.getUserClass(type);
            if (!AnnotationUtils.isCandidateClass(targetClass, RedisListener.class)) continue;
            var methods = MethodIntrospector.selectMethods(targetClass,
                    (MethodIntrospector.MetadataLookup<Set<RedisListener>>) method -> {
                        var annotated = AnnotatedElementUtils.getMergedRepeatableAnnotations(method,
                                RedisListener.class, RedisListeners.class);
                        return annotated.isEmpty() ? null : annotated;
                    });
            count += methods.size();
        }
        return count;
    }

    /**
     * 移除配置类自身与其 {@code @Bean} 方法产生的全部 bean 定义
     */
    private static List<String> removeConfiguration(ConfigurableListableBeanFactory beanFactory,
                                                    BeanDefinitionRegistry registry) {
        // 先收集再移除：工厂方法 bean 的声明类要在配置类 bean 定义还在时解析
        var toRemove = new ArrayList<String>();
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            if (AotBeanSupport.belongsToConfiguration(beanFactory, beanName, BOOTSTRAP_CONFIGURATION)) {
                toRemove.add(beanName);
            }
        }
        for (var beanName : toRemove) {
            registry.removeBeanDefinition(beanName);
            AotBeanSupport.removeDependsOn(beanFactory, beanName);
        }
        return toRemove;
    }

    private static void removeBeanDefinition(ConfigurableListableBeanFactory beanFactory, BeanDefinitionRegistry registry,
                                             String beanName, List<String> removed) {
        if (!registry.containsBeanDefinition(beanName)) return;
        registry.removeBeanDefinition(beanName);
        AotBeanSupport.removeDependsOn(beanFactory, beanName);
        removed.add(beanName);
    }

}
