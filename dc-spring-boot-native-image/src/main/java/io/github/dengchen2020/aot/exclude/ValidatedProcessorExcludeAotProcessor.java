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
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;
import org.springframework.validation.annotation.Validated;

import javax.lang.model.element.Modifier;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 按 {@code @Validated} 用量处理方法校验注解基础设施。
 * <ul>
 *     <li>没有任何 bean 在类级标注 {@code @Validated} → 移除 Boot 自动配置注册的
 *     {@code methodValidationPostProcessor}，运行期不再逐 bean 做代理资格判定</li>
 *     <li>有用到 → 构建期把「确认没有 {@code @Validated} 的 bean 类型」算好，生成查表版
 *     {@code MethodValidationExcludeFilter} 注册进容器；该过滤器由 Boot 的
 *     {@code FilteredMethodValidationPostProcessor} 织入 pointcut，运行期一次集合查找即可短路</li>
 * </ul>
 * <p>只处理由 {@code ValidationAutoConfiguration} 创建的处理器；用户自定义的
 * {@code MethodValidationPostProcessor} 原样保留。过滤器按类名精确匹配，运行期类型与构建期不一致时只退化为
 * 原有判定，不会漏掉需要校验的类。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class ValidatedProcessorExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(ValidatedProcessorExcludeAotProcessor.class);

    /** 容器中无 {@code @Validated} 时是否移除方法校验后处理器。 */
    static final String ENABLED = "dc.aot.auto-exclude.validated";

    private static final String VALIDATION_AUTO_CONFIGURATION =
            "org.springframework.boot.validation.autoconfigure.ValidationAutoConfiguration";

    private static final String METHOD_VALIDATION_POST_PROCESSOR = "methodValidationPostProcessor";

    private static final String GENERATED_PACKAGE = ValidatedProcessorExcludeAotProcessor.class.getPackageName();

    private static final String FILTER_SIMPLE_NAME = "MethodValidationExcludeFilter__Dc";

    private static final String FILTER_BEAN_NAME = "dcMethodValidationExcludeFilter";

    private static final String ROOT_BEAN_DEFINITION = "org.springframework.beans.factory.support.RootBeanDefinition";

    private static final String BEAN_DEFINITION_REGISTRY = "org.springframework.beans.factory.support.BeanDefinitionRegistry";

    private static final String BEAN_DEFINITION = "org.springframework.beans.factory.config.BeanDefinition";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(METHOD_VALIDATION_POST_PROCESSOR)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        if (!belongsToBootAutoConfiguration(beanFactory)) return null;
        var beanTypes = AotBeanSupport.beanTypes(beanFactory, log, "保留方法校验后处理器");
        if (beanTypes == null) return null;
        var validatedCount = 0;
        var nonValidatedTypes = new LinkedHashSet<String>();
        for (var type : beanTypes) {
            var targetClass = ClassUtils.getUserClass(type);
            if (AotBeanSupport.hasTypeAnnotation(targetClass, Validated.class)) {
                validatedCount++;
            } else {
                nonValidatedTypes.add(targetClass.getName());
            }
        }
        if (validatedCount == 0) {
            registry.removeBeanDefinition(METHOD_VALIDATION_POST_PROCESSOR);
            AotBeanSupport.removeDependsOn(beanFactory, METHOD_VALIDATION_POST_PROCESSOR);
            log.info("[dc-aot] 容器中无 @Validated，已移除方法校验后处理器");
            return null;
        }
        if (nonValidatedTypes.isEmpty()) return null;
        log.info("[dc-aot] @Validated 类 {} 个，已生成查表版方法校验过滤器替换运行期注解判定，可跳过 {} 个类型",
                validatedCount, nonValidatedTypes.size());
        return new Contribution(nonValidatedTypes);
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * 用户自定义的处理器替换了 Boot 默认实现时，无法保证其接收 {@code MethodValidationExcludeFilter}，不做处理
     */
    private static boolean belongsToBootAutoConfiguration(ConfigurableListableBeanFactory beanFactory) {
        var factoryMethod = AotBeanSupport.factoryMethod(beanFactory, METHOD_VALIDATION_POST_PROCESSOR);
        return factoryMethod != null
                && VALIDATION_AUTO_CONFIGURATION.equals(
                ClassUtils.getUserClass(factoryMethod.getDeclaringClass()).getName());
    }

    private record Contribution(Set<String> nonValidatedTypes) implements BeanFactoryInitializationAotContribution {

        @Override
        public void applyTo(GenerationContext generationContext, BeanFactoryInitializationCode initialization) {
            var filterType = GENERATED_PACKAGE + "." + FILTER_SIMPLE_NAME;
            generationContext.getGeneratedFiles().addSourceFile(filterType, filterSource(nonValidatedTypes));
            // 必须注册 bean 定义：处理器创建时经 ObjectProvider 收集过滤器，singleton 同样能被收集，
            // 但 bean 定义可保持 Role 与正常生命周期，且不依赖手写 setBeanFactory
            var method = initialization.getMethods().add("registerDcMethodValidationFilter", builder -> builder
                    .addModifiers(Modifier.PUBLIC, Modifier.STATIC)
                    .addParameter(ConfigurableListableBeanFactory.class, BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE)
                    .addStatement("var definition = new $L($L.class)", ROOT_BEAN_DEFINITION, filterType)
                    .addStatement("definition.setRole($L.ROLE_INFRASTRUCTURE)", BEAN_DEFINITION)
                    // 方法引用实例化，避免 native-image 下依赖构造器反射
                    .addStatement("definition.setInstanceSupplier($L::new)", filterType)
                    .addStatement("(($L) $L).registerBeanDefinition($S, definition)",
                            BEAN_DEFINITION_REGISTRY, BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE, FILTER_BEAN_NAME));
            initialization.addInitializer(method.toMethodReference());
        }

        private static String filterSource(Set<String> nonValidatedTypes) {
            var source = new StringBuilder();
            source.append("package ").append(GENERATED_PACKAGE).append(";\n\n")
                    .append("import java.util.Set;\n")
                    .append("import org.springframework.aot.generate.Generated;\n")
                    .append("import org.springframework.boot.validation.beanvalidation.MethodValidationExcludeFilter;\n\n")
                    .append("/** 构建期生成：确认没有 @Validated 的 bean 类型，运行期一次集合查找直接短路。 */\n")
                    .append("@Generated\n")
                    .append("public final class ").append(FILTER_SIMPLE_NAME)
                    .append(" implements MethodValidationExcludeFilter {\n\n")
                    .append("    private static final Set<String> NON_VALIDATED = Set.of(");
            var entries = new StringBuilder();
            for (var typeName : nonValidatedTypes) {
                if (!entries.isEmpty()) entries.append(", ");
                entries.append(quote(typeName));
            }
            source.append(entries).append(");\n\n")
                    .append("    @Override\n")
                    .append("    public boolean isExcluded(Class<?> type) {\n")
                    .append("        return NON_VALIDATED.contains(type.getName());\n")
                    .append("    }\n}\n");
            return source.toString();
        }

        private static String quote(String value) {
            return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
        }
    }

}
