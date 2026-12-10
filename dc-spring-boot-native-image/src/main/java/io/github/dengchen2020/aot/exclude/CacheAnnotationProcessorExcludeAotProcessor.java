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
import org.springframework.cache.config.CacheManagementConfigUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.util.ArrayList;
import java.util.List;

/**
 * 容器中没有任何 bean 使用 Spring Cache 注解时，移除整套缓存注解切面基础设施。
 * <p>移除 {@code ProxyCachingConfiguration} 配置类本身、它注册的切面/操作源/拦截器，以及 ASPECTJ 模式的切面 bean；
 * 移除后 AOT 不再生成它们的注册代码，运行期也不再为 {@code @Cacheable} 等注解创建代理。
 * {@code CacheManager} 等 bean 不受影响，仍可手动使用。</p>
 * <p>判定覆盖容器中所有 bean 定义的类级与方法级注解（含父类与接口默认方法）；bean 类型无法确定时保守保留。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class CacheAnnotationProcessorExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(CacheAnnotationProcessorExcludeAotProcessor.class);

    /** 容器中无 Spring Cache 注解时是否移除缓存注解切面基础设施。 */
    static final String ENABLED = "dc.aot.auto-exclude.cache-annotations";

    private static final String PROXY_CACHING_CONFIGURATION = "org.springframework.cache.annotation.ProxyCachingConfiguration";

    private static final List<Class<? extends Annotation>> CACHE_ANNOTATIONS = List.of(
            org.springframework.cache.annotation.Cacheable.class,
            org.springframework.cache.annotation.CacheEvict.class,
            org.springframework.cache.annotation.CachePut.class,
            org.springframework.cache.annotation.Caching.class,
            org.springframework.cache.annotation.CacheConfig.class);

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(CacheManagementConfigUtils.CACHE_ADVISOR_BEAN_NAME)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留缓存注解切面");
        if (beanTypes == null) return null;
        if (beanTypes.stream().anyMatch(CacheAnnotationProcessorExcludeAotProcessor::usesCacheAnnotation)) return null;
        var removed = new ArrayList<String>();
        // 先收集再移除：工厂方法 bean 的声明类要在配置类 bean 定义还在时解析
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            if (belongsToProxyCachingConfiguration(beanFactory, beanName)) removed.add(beanName);
        }
        var aspectBeanName = CacheManagementConfigUtils.CACHE_ASPECT_BEAN_NAME;
        if (registry.containsBeanDefinition(aspectBeanName)) removed.add(aspectBeanName);
        for (var beanName : removed) {
            registry.removeBeanDefinition(beanName);
            AotBeanSupport.removeDependsOn(beanFactory, beanName);
        }
        if (!removed.isEmpty()) log.info("[dc-aot] 容器中无 Spring Cache 注解，已移除缓存注解切面基础设施：{}", removed);
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * 配置类自身以及其 {@code @Bean} 方法产生的 bean 定义都归属该配置
     */
    private static boolean belongsToProxyCachingConfiguration(ConfigurableListableBeanFactory beanFactory, String beanName) {
        var definition = beanFactory.getBeanDefinition(beanName);
        if (definition instanceof AbstractBeanDefinition abstractDefinition
                && PROXY_CACHING_CONFIGURATION.equals(abstractDefinition.getBeanClassName())) {
            return true;
        }
        var factoryMethod = AotBeanSupport.factoryMethod(beanFactory, beanName);
        return factoryMethod != null
                && PROXY_CACHING_CONFIGURATION.equals(ClassUtils.getUserClass(factoryMethod.getDeclaringClass()).getName());
    }

    private static boolean usesCacheAnnotation(Class<?> type) {
        for (var current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            if (hasCacheAnnotation(current)) return true;
        }
        for (var anInterface : ClassUtils.getAllInterfacesForClass(type)) {
            if (hasCacheAnnotation(anInterface)) return true;
        }
        for (var method : AotBeanSupport.allMethods(type)) {
            if (hasCacheAnnotation(method)) return true;
        }
        return false;
    }

    private static boolean hasCacheAnnotation(AnnotatedElement element) {
        for (var annotation : CACHE_ANNOTATIONS) {
            if (AnnotatedElementUtils.findMergedAnnotation(element, annotation) != null) return true;
        }
        return false;
    }

}
