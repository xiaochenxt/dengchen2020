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
import org.springframework.core.env.Environment;

import java.lang.reflect.AnnotatedElement;
import java.util.Set;

/**
 * 容器中没有任何 bean 使用 {@code @PersistenceContext} / {@code @PersistenceUnit} 时，
 * 移除 JPA 持久化上下文注入处理器。
 * <p>{@code PersistenceAnnotationBeanPostProcessor} 在 {@code postProcessMergedBeanDefinition}
 * 中对每个 bean 扫描类层级（含父类）的字段与方法注解；移除后每个 bean 少一次元数据构建。
 * {@code EntityManager} 通过构造器注入或 {@code @Autowired} 注入的用法不受影响。</p>
 * <p>判定覆盖类层级上所有字段与方法；bean 类型无法确定时保守保留。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class PersistenceAnnotationProcessorExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(PersistenceAnnotationProcessorExcludeAotProcessor.class);

    /** 容器中无 {@code @PersistenceContext} / {@code @PersistenceUnit} 时是否移除持久化上下文注入处理器。 */
    static final String ENABLED = "dc.aot.auto-exclude.persistence-context";

    private static final String ANNOTATION_PROCESSOR =
            "org.springframework.context.annotation.internalPersistenceAnnotationProcessor";

    private static final Set<String> PERSISTENCE_ANNOTATIONS = Set.of(
            "jakarta.persistence.PersistenceContext",
            "jakarta.persistence.PersistenceUnit",
            "javax.persistence.PersistenceContext",
            "javax.persistence.PersistenceUnit");

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(ANNOTATION_PROCESSOR)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留持久化上下文注入处理器");
        if (beanTypes == null) return null;
        if (beanTypes.stream().anyMatch(PersistenceAnnotationProcessorExcludeAotProcessor::usesPersistenceAnnotation)) {
            return null;
        }
        registry.removeBeanDefinition(ANNOTATION_PROCESSOR);
        AotBeanSupport.removeDependsOn(beanFactory, ANNOTATION_PROCESSOR);
        log.info("[dc-aot] 容器中无 @PersistenceContext / @PersistenceUnit，已移除持久化上下文注入处理器");
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * 与 {@code PersistenceAnnotationBeanPostProcessor#buildPersistenceMetadata} 一致：类层级上的字段与方法
     */
    private static boolean usesPersistenceAnnotation(Class<?> type) {
        // 框架自身类（如 JpaRepositoryFactoryBean 上 @PersistenceContext 标注的 setEntityManager）不算用户用法，
        // 其依赖在 AOT 生成代码中已通过属性值直接注入
        if (type.getName().startsWith("org.springframework.")) return false;
        for (var current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            for (var field : current.getDeclaredFields()) {
                if (hasPersistenceAnnotation(field)) return true;
            }
            for (var method : current.getDeclaredMethods()) {
                if (hasPersistenceAnnotation(method)) return true;
            }
        }
        return false;
    }

    private static boolean hasPersistenceAnnotation(AnnotatedElement element) {
        for (var annotation : element.getAnnotations()) {
            if (PERSISTENCE_ANNOTATIONS.contains(annotation.annotationType().getName())) return true;
        }
        return false;
    }

}
