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
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.config.TaskManagementConfigUtils;
import org.springframework.util.ClassUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 按 {@link Scheduled}（含 {@code @DcScheduled} 这类元注解）与 {@link Async} 的用量裁剪调度注解基础设施：
 * 对应注解没有任何 bean 使用时，移除注解处理器与承载它们的配置类
 * （{@code SchedulingConfiguration} / dc core 的 {@code SchedulingAutoConfiguration} / {@code ProxyAsyncConfiguration}）。
 * <p>判定覆盖容器中所有 bean 定义的类、类级注解、方法（含父类与接口默认方法）；
 * bean 类型无法确定时保守保留。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class ScheduledAsyncProcessorExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(ScheduledAsyncProcessorExcludeAotProcessor.class);

    /** 容器中无 {@link Scheduled} 方法时是否移除定时任务注解处理器。 */
    static final String SCHEDULING_ENABLED = "dc.aot.auto-exclude.scheduling";

    /** 容器中无 {@link Async} 时是否移除异步注解处理器。 */
    static final String ASYNC_ENABLED = "dc.aot.auto-exclude.async";

    private static final String SCHEDULING_CONFIGURATION = "org.springframework.scheduling.annotation.SchedulingConfiguration";

    private static final String PROXY_ASYNC_CONFIGURATION = "org.springframework.scheduling.annotation.ProxyAsyncConfiguration";

    private static final String DC_SCHEDULING_AUTO_CONFIGURATION = "io.github.dengchen2020.core.scheduled.SchedulingAutoConfiguration";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        var environment = beanFactory.getBean(Environment.class);
        var scheduledProcessor = TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME;
        var asyncProcessor = TaskManagementConfigUtils.ASYNC_ANNOTATION_PROCESSOR_BEAN_NAME;
        if (!registry.containsBeanDefinition(scheduledProcessor) && !registry.containsBeanDefinition(asyncProcessor)) {
            return null;
        }
        var schedulingEnabled = environment.getProperty(SCHEDULING_ENABLED, Boolean.class, true);
        var asyncEnabled = environment.getProperty(ASYNC_ENABLED, Boolean.class, true);
        if (!schedulingEnabled && !asyncEnabled) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留注解处理器");
        if (beanTypes == null) return null;
        if (schedulingEnabled && registry.containsBeanDefinition(scheduledProcessor)
                && beanTypes.stream().noneMatch(ScheduledAsyncProcessorExcludeAotProcessor::usesScheduled)) {
            var removed = removeConfiguration(beanFactory, registry, SCHEDULING_CONFIGURATION);
            removeBeanDefinition(beanFactory, registry, scheduledProcessor, removed);
            removeBeanDefinition(beanFactory, registry, DC_SCHEDULING_AUTO_CONFIGURATION, removed);
            log.info("[dc-aot] 容器中无 @Scheduled 方法，已移除定时任务注解处理器：{}", removed);
        }
        if (asyncEnabled && registry.containsBeanDefinition(asyncProcessor)
                && beanTypes.stream().noneMatch(ScheduledAsyncProcessorExcludeAotProcessor::usesAsync)) {
            var removed = removeConfiguration(beanFactory, registry, PROXY_ASYNC_CONFIGURATION);
            removeBeanDefinition(beanFactory, registry, asyncProcessor, removed);
            log.info("[dc-aot] 容器中无 @Async，已移除异步注解处理器：{}", removed);
        }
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
                                                    BeanDefinitionRegistry registry, String configurationClassName) {
        // 先收集再移除：工厂方法 bean 的声明类要在配置类 bean 定义还在时解析
        var toRemove = new ArrayList<String>();
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            if (AotBeanSupport.belongsToConfiguration(beanFactory, beanName, configurationClassName)) {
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

    private static boolean usesScheduled(Class<?> type) {
        for (var method : AotBeanSupport.allMethods(type)) {
            if (AnnotatedElementUtils.findMergedAnnotation(method, Scheduled.class) != null) return true;
        }
        return false;
    }

    private static boolean usesAsync(Class<?> type) {
        for (var current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            if (AnnotatedElementUtils.findMergedAnnotation(current, Async.class) != null) return true;
        }
        for (var anInterface : ClassUtils.getAllInterfacesForClass(type)) {
            if (AnnotatedElementUtils.findMergedAnnotation(anInterface, Async.class) != null) return true;
        }
        for (var method : AotBeanSupport.allMethods(type)) {
            if (AnnotatedElementUtils.findMergedAnnotation(method, Async.class) != null) return true;
        }
        return false;
    }

}
