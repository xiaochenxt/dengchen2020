package io.github.dengchen2020.aot.exclude.annotation;

import io.github.dengchen2020.aot.exclude.AotBeanSupport;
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
import org.springframework.core.env.Environment;

/**
 * 容器中没有任何 {@code @Aspect} 时，让自动代理创建器跳过 AspectJ 切面扫描。
 * <p>{@code AnnotationAwareAspectJAutoProxyCreator#buildAspectJAdvisors} 会遍历容器中全部 bean 名，
 * 逐个解析类型并判定是否为切面（且在实例化前的首次代理创建时触发）。没有切面时通过给
 * {@code includePatterns} 设置永不匹配的名称模式，使这段遍历在名称匹配阶段就短路，
 * 不再解析类型与注解；advisor 检索、事务与缓存代理等其余职责不受影响。</p>
 * <p>只处理 Boot 默认注册的自动代理创建器；用户显式配置 {@code <aop:include>} 或替换创建器类型时不处理。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class AspectJAdvisorsExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(AspectJAdvisorsExcludeAotProcessor.class);

    /** 容器中无 {@code @Aspect} 时是否跳过切面扫描。 */
    static final String ENABLED = "dc.aot.auto-exclude.aspectj";

    private static final String AUTO_PROXY_CREATOR = "org.springframework.aop.config.internalAutoProxyCreator";

    private static final String ANNOTATION_AWARE_AUTO_PROXY_CREATOR =
            "org.springframework.aop.aspectj.annotation.AnnotationAwareAspectJAutoProxyCreator";

    /** 与任何 bean 名都不匹配的模式，令切面扫描在名称匹配阶段直接跳过 */
    private static final String NO_MATCH_PATTERN = "dc-aot-no-aspect";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(AUTO_PROXY_CREATOR)) return null;
        var definition = beanFactory.getBeanDefinition(AUTO_PROXY_CREATOR);
        if (!(definition instanceof AbstractBeanDefinition abstractDefinition)) return null;
        // 没引入 AspectJ 时 Boot 用 InfrastructureAdvisorAutoProxyCreator，本来就不做切面扫描
        if (!ANNOTATION_AWARE_AUTO_PROXY_CREATOR.equals(abstractDefinition.getBeanClassName())) return null;
        // 已显式配置 aop:include 时不覆盖用户语义
        if (abstractDefinition.getPropertyValues().contains("includePatterns")) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留 AspectJ 切面扫描");
        if (beanTypes == null) return null;
        if (beanTypes.stream().anyMatch(AspectJAdvisorsExcludeAotProcessor::isAspect)) return null;
        AotBeanSupport.addPropertyValue(beanFactory, AUTO_PROXY_CREATOR, "includePatterns", new String[]{NO_MATCH_PATTERN});
        log.info("[dc-aot] 容器中无 @Aspect，已跳过自动代理创建器的切面扫描");
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * 按类名匹配，避免为本模块引入 aspectj 依赖
     */
    private static boolean isAspect(Class<?> type) {
        return MergedAnnotations.from(type, MergedAnnotations.SearchStrategy.TYPE_HIERARCHY).stream()
                .anyMatch(annotation -> annotation.getType().getName().equals("org.aspectj.lang.annotation.Aspect"));
    }

}
