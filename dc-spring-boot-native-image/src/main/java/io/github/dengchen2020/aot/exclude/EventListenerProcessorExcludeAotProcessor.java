package io.github.dengchen2020.aot.exclude;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aot.generate.GenerationContext;
import org.springframework.aot.hint.MemberCategory;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.aot.BeanFactoryInitializationCode;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.BeanDefinitionRegistry;
import org.springframework.context.annotation.AnnotationConfigUtils;
import org.springframework.context.event.EventListener;
import org.springframework.context.event.EventListenerMethodProcessor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

import javax.lang.model.element.Modifier;
import java.util.ArrayList;
import java.util.List;

/**
 * 按 {@link EventListener} 用量处理事件监听注解基础设施。
 * <ul>
 *     <li>没有任何 bean 使用 → 移除 {@code internalEventListenerProcessor} 与 {@code internalEventListenerFactory}
 *     （{@link AnnotationConfigUtils} 注册的基础设施，无法用 {@code spring.autoconfigure.exclude} 排除）</li>
 *     <li>有用到 → 构建期把「确认没有 {@code @EventListener} 方法的类」算好，生成子类在
 *     {@code afterSingletonsInstantiated} 里预填父类的非注解类缓存，父类遍历 bean 时直接跳过这些类，
 *     不再逐类做方法扫描；受 {@code dc.aot.auto-exclude.subclass-rewrite} 开关控制，
 *     native 下反射受限时自动退回父类全量扫描</li>
 * </ul>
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

    private static final String GENERATED_PACKAGE = EventListenerProcessorExcludeAotProcessor.class.getPackageName();

    private static final String PROCESSOR_SIMPLE_NAME = "EventListenerMethodProcessor__Dc";

    private static final String ROOT_BEAN_DEFINITION = "org.springframework.beans.factory.support.RootBeanDefinition";

    private static final String BEAN_DEFINITION_REGISTRY = "org.springframework.beans.factory.support.BeanDefinitionRegistry";

    private static final String BEAN_DEFINITION = "org.springframework.beans.factory.config.BeanDefinition";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        var processorBeanName = AnnotationConfigUtils.EVENT_LISTENER_PROCESSOR_BEAN_NAME;
        if (!registry.containsBeanDefinition(processorBeanName)) return null;
        var environment = beanFactory.getBean(Environment.class);
        if (!environment.getProperty(ENABLED, Boolean.class, true)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留事件监听注解处理器");
        if (beanTypes == null) return null;
        var nonAnnotatedTypes = new ArrayList<Class<?>>();
        var listenerCount = 0;
        for (var type : beanTypes) {
            var targetClass = ClassUtils.getUserClass(type);
            if (declaresEventListener(targetClass)) {
                listenerCount++;
            } else if (java.lang.reflect.Modifier.isPublic(targetClass.getModifiers())
                    && targetClass.getCanonicalName() != null && !nonAnnotatedTypes.contains(targetClass)) {
                // 生成源码要引用类字面量，包私有类与匿名类无法从本包访问，保持原样扫描
                nonAnnotatedTypes.add(targetClass);
            }
        }
        if (listenerCount == 0) {
            registry.removeBeanDefinition(processorBeanName);
            registry.removeBeanDefinition(AnnotationConfigUtils.EVENT_LISTENER_FACTORY_BEAN_NAME);
            AotBeanSupport.removeDependsOn(beanFactory, processorBeanName);
            AotBeanSupport.removeDependsOn(beanFactory, AnnotationConfigUtils.EVENT_LISTENER_FACTORY_BEAN_NAME);
            log.info("[dc-aot] 容器中无 @EventListener 方法，已移除事件监听注解处理器");
            return null;
        }
        if (!environment.getProperty(AotBeanSupport.SUBCLASS_REWRITE, Boolean.class, true)) {
            log.info("[dc-aot] 已关闭子类重写，保留 @EventListener 运行期扫描");
            return null;
        }
        if (nonAnnotatedTypes.isEmpty()) return null;
        registry.removeBeanDefinition(processorBeanName);
        AotBeanSupport.removeDependsOn(beanFactory, processorBeanName);
        log.info("[dc-aot] @EventListener 类 {} 个，已生成查表版事件监听处理器，可跳过 {} 个类型的方法扫描",
                listenerCount, nonAnnotatedTypes.size());
        return new Contribution(nonAnnotatedTypes);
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

    private record Contribution(List<Class<?>> nonAnnotatedTypes) implements BeanFactoryInitializationAotContribution {

        @Override
        public void applyTo(GenerationContext generationContext, BeanFactoryInitializationCode initialization) {
            var processorType = GENERATED_PACKAGE + "." + PROCESSOR_SIMPLE_NAME;
            generationContext.getGeneratedFiles().addSourceFile(processorType, processorSource(nonAnnotatedTypes));
            // 子类反射读取父类的非注解类缓存，需要字段可达
            generationContext.getRuntimeHints().reflection().registerType(
                    EventListenerMethodProcessor.class, MemberCategory.DECLARED_FIELDS);
            var method = initialization.getMethods().add("registerDcEventListenerProcessor", builder -> builder
                    .addModifiers(Modifier.PUBLIC, Modifier.STATIC)
                    .addParameter(ConfigurableListableBeanFactory.class, BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE)
                    .addStatement("var definition = new $L($L.class)", ROOT_BEAN_DEFINITION, processorType)
                    .addStatement("definition.setRole($L.ROLE_INFRASTRUCTURE)", BEAN_DEFINITION)
                    // 方法引用实例化，避免 native-image 下依赖构造器反射
                    .addStatement("definition.setInstanceSupplier($L::new)", processorType)
                    .addStatement("(($L) $L).registerBeanDefinition($S, definition)", BEAN_DEFINITION_REGISTRY,
                            BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE,
                            AnnotationConfigUtils.EVENT_LISTENER_PROCESSOR_BEAN_NAME));
            initialization.addInitializer(method.toMethodReference());
        }

        private static String processorSource(List<Class<?>> nonAnnotatedTypes) {
            var source = new StringBuilder();
            source.append("package ").append(GENERATED_PACKAGE).append(";\n\n")
                    .append("import java.util.Arrays;\n")
                    .append("import java.util.Set;\n")
                    .append("import org.springframework.aot.generate.Generated;\n")
                    .append("import org.springframework.context.event.EventListenerMethodProcessor;\n")
                    .append("import org.springframework.util.ReflectionUtils;\n\n")
                    .append("/** 构建期生成：预填父类的非注解类缓存，跳过逐类方法扫描。 */\n")
                    .append("@Generated\n")
                    .append("public final class ").append(PROCESSOR_SIMPLE_NAME)
                    .append(" extends EventListenerMethodProcessor {\n\n")
                    .append("    private static final Class<?>[] NON_ANNOTATED = new Class<?>[]{");
            var entries = new StringBuilder();
            for (var type : nonAnnotatedTypes) {
                if (!entries.isEmpty()) entries.append(", ");
                entries.append(type.getCanonicalName()).append(".class");
            }
            source.append(entries).append("};\n\n")
                    .append("    @Override\n")
                    .append("    public void afterSingletonsInstantiated() {\n")
                    .append("        try {\n")
                    .append("            var field = ReflectionUtils.findField(EventListenerMethodProcessor.class, ")
                    .append("\"nonAnnotatedClasses\");\n")
                    .append("            if (field != null) {\n")
                    .append("                ReflectionUtils.makeAccessible(field);\n")
                    .append("                if (ReflectionUtils.getField(field, this) instanceof Set<?> nonAnnotated) {\n")
                    .append("                    @SuppressWarnings(\"unchecked\")\n")
                    .append("                    var classes = (Set<Class<?>>) nonAnnotated;\n")
                    .append("                    classes.addAll(Arrays.asList(NON_ANNOTATED));\n")
                    .append("                }\n")
                    .append("            }\n")
                    .append("        } catch (RuntimeException ignored) {\n")
                    .append("            // 反射受限时退回父类全量扫描\n")
                    .append("        }\n")
                    .append("        super.afterSingletonsInstantiated();\n")
                    .append("    }\n}\n");
            return source.toString();
        }
    }

}
