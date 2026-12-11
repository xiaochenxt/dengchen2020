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
import org.springframework.stereotype.Repository;

/**
 * 容器中没有任何 bean 标注 {@code @Repository} 时，移除持久化异常转换处理器。
 * <p>{@code PersistenceExceptionTranslationPostProcessor} 在每个 bean 初始化后判定其类型是否标注
 * {@code @Repository} 并创建异常转换代理；没有 {@code @Repository} 时这段判定恒为空，移除后不再执行。
 * Spring Data Repository 的异常转换由 Spring Data 自身完成，不受影响。</p>
 * <p>只处理 Boot 自动配置创建的处理器；用户自定义的处理器原样保留。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class RepositoryExceptionTranslationExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RepositoryExceptionTranslationExcludeAotProcessor.class);

    /** 容器中无 {@code @Repository} 时是否移除持久化异常转换处理器。 */
    static final String ENABLED = "dc.aot.auto-exclude.repository-exception-translation";

    private static final String POST_PROCESSOR = "persistenceExceptionTranslationPostProcessor";

    private static final String AUTO_CONFIGURATION =
            "org.springframework.boot.persistence.autoconfigure.PersistenceExceptionTranslationAutoConfiguration";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(POST_PROCESSOR)) return null;
        if (!AotBeanSupport.belongsToConfiguration(beanFactory, POST_PROCESSOR, AUTO_CONFIGURATION)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留持久化异常转换处理器");
        if (beanTypes == null) return null;
        if (beanTypes.stream().anyMatch(type -> AotBeanSupport.hasTypeAnnotation(type, Repository.class))) return null;
        registry.removeBeanDefinition(POST_PROCESSOR);
        AotBeanSupport.removeDependsOn(beanFactory, POST_PROCESSOR);
        log.info("[dc-aot] 容器中无 @Repository，已移除持久化异常转换处理器");
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

}
