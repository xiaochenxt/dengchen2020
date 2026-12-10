package io.github.dengchen2020.aot.exclude;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;

/**
 * 容器中没有任何 bean 使用 {@link EventListener} 时，移除事件监听注解处理器与监听器工厂。
 * <p>这两个是 {@link AnnotationConfigUtils} 注册的基础设施 bean，无法用 {@code spring.autoconfigure.exclude} 排除，
 * 只能在 bean 定义层移除；移除后 AOT 不再生成它们的注册代码，{@link EventListener} 注解不再被扫描，
 * {@code ApplicationListener} 接口实现不受影响。</p>
 * <p>判定覆盖容器中所有 bean 定义的方法（含父类、接口默认方法与 {@code @TransactionalEventListener} 这类元注解）；
 * bean 类型无法确定时保守保留。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class EventListenerProcessorExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(EventListenerProcessorExcludeAotProcessor.class);

    /** 容器中无 {@link EventListener} 方法时是否移除事件监听注解处理器。 */
    static final String ENABLED = "dc.aot.auto-exclude.event-listener";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(AnnotationConfigUtils.EVENT_LISTENER_PROCESSOR_BEAN_NAME)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留事件监听注解处理器");
        if (beanTypes == null) return null;
        if (beanTypes.stream().anyMatch(EventListenerProcessorExcludeAotProcessor::declaresEventListener)) return null;
        registry.removeBeanDefinition(AnnotationConfigUtils.EVENT_LISTENER_PROCESSOR_BEAN_NAME);
        registry.removeBeanDefinition(AnnotationConfigUtils.EVENT_LISTENER_FACTORY_BEAN_NAME);
        AotBeanSupport.removeDependsOn(beanFactory, AnnotationConfigUtils.EVENT_LISTENER_PROCESSOR_BEAN_NAME);
        AotBeanSupport.removeDependsOn(beanFactory, AnnotationConfigUtils.EVENT_LISTENER_FACTORY_BEAN_NAME);
        log.info("[dc-aot] 容器中无 @EventListener 方法，已移除事件监听注解处理器");
        return null;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    private static boolean declaresEventListener(Class<?> type) {
        for (var method : AotBeanSupport.allMethods(type)) {
            if (AnnotatedElementUtils.findMergedAnnotation(method, EventListener.class) != null) return true;
        }
        return false;
    }

}
