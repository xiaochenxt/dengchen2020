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
 * 按注解用量移除 Spring 韧性方法（重试与并发限制）的基础设施。
 * <ul>
 *     <li>无 {@code @Retryable} → 移除 {@code RetryAnnotationBeanPostProcessor}</li>
 *     <li>无 {@code @ConcurrencyLimit} → 移除 {@code ConcurrencyLimitBeanPostProcessor}</li>
 *     <li>两者都无 → 连 {@code ResilientMethodsConfiguration} 配置类一并移除</li>
 * </ul>
 * <p>移除后 AOT 不再生成它们的注册代码，运行期也不再扫描这些注解。</p>
 * <p>判定覆盖容器中所有 bean 定义的类级与方法级注解（含父类与接口默认方法）；bean 类型无法确定时保守保留。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class ResilientMethodsExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(ResilientMethodsExcludeAotProcessor.class);

    /** 是否按注解用量移除韧性方法基础设施。 */
    static final String ENABLED = "dc.aot.auto-exclude.resilient-methods";

    private static final String CONFIGURATION = "org.springframework.resilience.annotation.ResilientMethodsConfiguration";

    private static final String RETRY_PROCESSOR = "org.springframework.resilience.annotation.internalRetryAnnotationProcessor";

    private static final String CONCURRENCY_LIMIT_PROCESSOR =
            "org.springframework.resilience.annotation.internalConcurrencyLimitProcessor";

    private static final String RETRYABLE = "org.springframework.resilience.annotation.Retryable";

    private static final String CONCURRENCY_LIMIT = "org.springframework.resilience.annotation.ConcurrencyLimit";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(RETRY_PROCESSOR) && !registry.containsBeanDefinition(CONCURRENCY_LIMIT_PROCESSOR)) {
            return null;
        }
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留韧性方法注解处理器");
        if (beanTypes == null) return null;
        var usesRetryable = beanTypes.stream().anyMatch(type -> usesAnnotation(type, RETRYABLE));
        var usesConcurrencyLimit = beanTypes.stream().anyMatch(type -> usesAnnotation(type, CONCURRENCY_LIMIT));
        var removed = new ArrayList<String>();
        if (!usesRetryable && !usesConcurrencyLimit) {
            removed.addAll(removeConfiguration(beanFactory, registry));
        } else {
            if (!usesRetryable) removeBeanDefinition(beanFactory, registry, RETRY_PROCESSOR, removed);
            if (!usesConcurrencyLimit) removeBeanDefinition(beanFactory, registry, CONCURRENCY_LIMIT_PROCESSOR, removed);
        }
        if (!removed.isEmpty()) log.info("[dc-aot] 已按注解用量移除韧性方法基础设施：{}", removed);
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

    private static void removeBeanDefinition(ConfigurableListableBeanFactory beanFactory, BeanDefinitionRegistry registry,
                                             String beanName, List<String> removed) {
        if (!registry.containsBeanDefinition(beanName)) return;
        registry.removeBeanDefinition(beanName);
        AotBeanSupport.removeDependsOn(beanFactory, beanName);
        removed.add(beanName);
    }

    private static boolean belongsToConfiguration(ConfigurableListableBeanFactory beanFactory, String beanName) {
        var definition = beanFactory.getBeanDefinition(beanName);
        if (definition instanceof AbstractBeanDefinition abstractDefinition
                && CONFIGURATION.equals(abstractDefinition.getBeanClassName())) {
            return true;
        }
        var factoryMethod = AotBeanSupport.factoryMethod(beanFactory, beanName);
        return factoryMethod != null
                && CONFIGURATION.equals(ClassUtils.getUserClass(factoryMethod.getDeclaringClass()).getName());
    }

    private static boolean usesAnnotation(Class<?> type, String annotationClassName) {
        for (var current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            if (hasAnnotation(current, annotationClassName)) return true;
        }
        for (var anInterface : ClassUtils.getAllInterfacesForClass(type)) {
            if (hasAnnotation(anInterface, annotationClassName)) return true;
        }
        for (var method : AotBeanSupport.allMethods(type)) {
            if (hasAnnotation(method, annotationClassName)) return true;
        }
        return false;
    }

    /**
     * 按类名匹配，避免为本模块引入额外依赖
     */
    private static boolean hasAnnotation(AnnotatedElement element, String annotationClassName) {
        return MergedAnnotations.from(element, SearchStrategy.TYPE_HIERARCHY).stream()
                .anyMatch(annotation -> annotation.getType().getName().equals(annotationClassName));
    }

}
