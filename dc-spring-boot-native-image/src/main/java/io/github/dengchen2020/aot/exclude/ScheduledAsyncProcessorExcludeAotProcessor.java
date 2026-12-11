package io.github.dengchen2020.aot.exclude;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aot.generate.GenerationContext;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.aot.BeanFactoryInitializationCode;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.config.TaskManagementConfigUtils;
import org.springframework.util.ClassUtils;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 按 {@link Scheduled}（含 {@code @DcScheduled} 这类元注解）与 {@link Async} 的用量处理调度注解基础设施。
 * <ul>
 *     <li>没有任何 bean 使用 → 移除对应的注解处理器与承载它们的配置类
 *     （{@code SchedulingConfiguration} / dc core 的 {@code SchedulingAutoConfiguration} / {@code ProxyAsyncConfiguration}）</li>
 *     <li>定时任务有用到 → 构建期把「带 {@code @Scheduled} 方法的类」算好，生成查表版
 *     {@code ScheduledAnnotationBeanPostProcessor} 替换原处理器，运行期只扫描命中的少数类，
 *     不再对全部 bean 做类注解检查；受 {@code dc.aot.auto-exclude.subclass-rewrite} 开关控制</li>
 * </ul>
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

    private static final String GENERATED_PACKAGE = ScheduledAsyncProcessorExcludeAotProcessor.class.getPackageName();

    private static final String PROCESSOR_SIMPLE_NAME = "ScheduledAnnotationBeanPostProcessor__Dc";

    private static final String ROOT_BEAN_DEFINITION = "org.springframework.beans.factory.support.RootBeanDefinition";

    private static final String BEAN_DEFINITION_REGISTRY = "org.springframework.beans.factory.support.BeanDefinitionRegistry";

    private static final String BEAN_DEFINITION = "org.springframework.beans.factory.config.BeanDefinition";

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
        BeanFactoryInitializationAotContribution contribution = null;
        if (schedulingEnabled && registry.containsBeanDefinition(scheduledProcessor)) {
            contribution = processScheduled(beanFactory, registry, environment, beanTypes);
        }
        if (asyncEnabled && registry.containsBeanDefinition(asyncProcessor)
                && beanTypes.stream().noneMatch(ScheduledAsyncProcessorExcludeAotProcessor::usesAsync)) {
            var removed = removeConfiguration(beanFactory, registry, PROXY_ASYNC_CONFIGURATION);
            removeBeanDefinition(beanFactory, registry, asyncProcessor, removed);
            log.info("[dc-aot] 容器中无 @Async，已移除异步注解处理器：{}", removed);
        }
        return contribution;
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    private static @Nullable BeanFactoryInitializationAotContribution processScheduled(
            ConfigurableListableBeanFactory beanFactory, BeanDefinitionRegistry registry, Environment environment,
            List<Class<?>> beanTypes) {
        var scheduledClasses = new LinkedHashSet<String>();
        for (var type : beanTypes) {
            if (usesScheduled(type)) scheduledClasses.add(ClassUtils.getUserClass(type).getName());
        }
        if (scheduledClasses.isEmpty()) {
            var removed = removeConfiguration(beanFactory, registry, SCHEDULING_CONFIGURATION);
            removeBeanDefinition(beanFactory, registry,
                    TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME, removed);
            removeBeanDefinition(beanFactory, registry, DC_SCHEDULING_AUTO_CONFIGURATION, removed);
            log.info("[dc-aot] 容器中无 @Scheduled 方法，已移除定时任务注解处理器：{}", removed);
            return null;
        }
        if (!environment.getProperty(AotBeanSupport.SUBCLASS_REWRITE, Boolean.class, true)) {
            log.info("[dc-aot] 已关闭子类重写，保留 @Scheduled 运行期扫描");
            return null;
        }
        var processorBeanName = TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME;
        registry.removeBeanDefinition(processorBeanName);
        AotBeanSupport.removeDependsOn(beanFactory, processorBeanName);
        log.info("[dc-aot] @Scheduled 方法所在类 {} 个，已生成查表版定时注解处理器替换运行期扫描", scheduledClasses.size());
        return new ScheduledContribution(scheduledClasses);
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

    private record ScheduledContribution(Set<String> scheduledClasses) implements BeanFactoryInitializationAotContribution {

        @Override
        public void applyTo(GenerationContext generationContext, BeanFactoryInitializationCode initialization) {
            var processorType = GENERATED_PACKAGE + "." + PROCESSOR_SIMPLE_NAME;
            generationContext.getGeneratedFiles().addSourceFile(processorType, processorSource(scheduledClasses));
            var method = initialization.getMethods().add("registerDcScheduledAnnotationProcessor", builder -> builder
                    .addModifiers(Modifier.PUBLIC, Modifier.STATIC)
                    .addParameter(ConfigurableListableBeanFactory.class, BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE)
                    .addStatement("var definition = new $L($L.class)", ROOT_BEAN_DEFINITION, processorType)
                    .addStatement("definition.setRole($L.ROLE_INFRASTRUCTURE)", BEAN_DEFINITION)
                    // 方法引用实例化，避免 native-image 下依赖构造器反射
                    .addStatement("definition.setInstanceSupplier($L::new)", processorType)
                    .addStatement("(($L) $L).registerBeanDefinition($S, definition)", BEAN_DEFINITION_REGISTRY,
                            BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE,
                            TaskManagementConfigUtils.SCHEDULED_ANNOTATION_PROCESSOR_BEAN_NAME));
            initialization.addInitializer(method.toMethodReference());
        }

        private static String processorSource(Set<String> scheduledClasses) {
            var source = new StringBuilder();
            source.append("package ").append(GENERATED_PACKAGE).append(";\n\n")
                    .append("import java.util.Set;\n")
                    .append("import org.springframework.aop.framework.AopProxyUtils;\n")
                    .append("import org.springframework.aot.generate.Generated;\n")
                    .append("import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;\n")
                    .append("import org.springframework.util.ClassUtils;\n\n")
                    .append("/** 构建期生成：只有带 @Scheduled 方法的类才交给父类做方法扫描。 */\n")
                    .append("@Generated\n")
                    .append("public final class ").append(PROCESSOR_SIMPLE_NAME)
                    .append(" extends ScheduledAnnotationBeanPostProcessor {\n\n")
                    .append("    private static final Set<String> SCHEDULED_CLASSES = Set.of(");
            var entries = new StringBuilder();
            for (var className : scheduledClasses) {
                if (!entries.isEmpty()) entries.append(", ");
                entries.append(quote(className));
            }
            source.append(entries).append(");\n\n")
                    .append("    @Override\n")
                    .append("    public Object postProcessAfterInitialization(Object bean, String beanName) {\n")
                    .append("        var targetClass = AopProxyUtils.ultimateTargetClass(bean);\n")
                    .append("        for (var current = targetClass; current != null && current != Object.class; ")
                    .append("current = current.getSuperclass()) {\n")
                    .append("            if (SCHEDULED_CLASSES.contains(current.getName())) {\n")
                    .append("                return super.postProcessAfterInitialization(bean, beanName);\n")
                    .append("            }\n")
                    .append("        }\n")
                    .append("        for (var anInterface : ClassUtils.getAllInterfacesForClass(targetClass)) {\n")
                    .append("            if (SCHEDULED_CLASSES.contains(anInterface.getName())) {\n")
                    .append("                return super.postProcessAfterInitialization(bean, beanName);\n")
                    .append("            }\n")
                    .append("        }\n")
                    .append("        return bean;\n")
                    .append("    }\n}\n");
            return source.toString();
        }

        private static String quote(String value) {
            return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
        }
    }

}
