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
import org.springframework.core.MethodIntrospector;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.AnnotationUtils;
import org.springframework.core.env.Environment;
import org.springframework.data.redis.annotation.RedisListener;
import org.springframework.data.redis.annotation.RedisListeners;
import org.springframework.util.ClassUtils;

import javax.lang.model.element.Modifier;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 按 {@code @RedisListener} 用量处理 Spring Data Redis 的监听器注解基础设施。
 * <ul>
 *     <li>没有任何 bean 使用该注解 → 移除 {@code RedisListenerBootstrapConfiguration} 及其注解处理器、端点注册表</li>
 *     <li>有用到 → 构建期把「bean 名 → 带注解的方法」算好，生成继承
 *     {@code RedisListenerAnnotationBeanPostProcessor} 的查表版处理器替换原处理器，运行期不再遍历方法做注解扫描</li>
 * </ul>
 * <p>生成的子类只重写 {@code postProcessAfterInitialization} 的扫描部分，endpoint 创建、容器解析、
 * registrar 注册与 {@code RedisListenerConfigurer} 定制全部复用父类实现。</p>
 * <p>判定覆盖容器中所有 bean 定义的方法（含父类与接口默认方法）；bean 类型无法确定时保守保留原处理器。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class RedisListenerProcessorExcludeAotProcessor implements BeanFactoryInitializationAotProcessor, Ordered {

    private static final Logger log = LoggerFactory.getLogger(RedisListenerProcessorExcludeAotProcessor.class);

    /** 容器中无 {@code @RedisListener} 时是否移除监听器注解扫描基础设施。 */
    static final String ENABLED = "dc.aot.auto-exclude.redis-listeners";

    private static final String ANNOTATION_PROCESSOR =
            "org.springframework.data.redis.config.internalRedisListenerAnnotationProcessor";

    private static final String ENDPOINT_REGISTRY =
            "org.springframework.data.redis.config.internalRedisListenerEndpointRegistry";

    private static final String BOOTSTRAP_CONFIGURATION =
            "org.springframework.data.redis.config.RedisListenerBootstrapConfiguration";

    private static final String GENERATED_PACKAGE = RedisListenerProcessorExcludeAotProcessor.class.getPackageName();

    private static final String DATA_SIMPLE_NAME = "RedisListenerData__Dc";

    private static final String PROCESSOR_SIMPLE_NAME = "RedisListenerAnnotationBeanPostProcessor__Dc";

    private static final String ROOT_BEAN_DEFINITION = "org.springframework.beans.factory.support.RootBeanDefinition";

    private static final String BEAN_DEFINITION_REGISTRY = "org.springframework.beans.factory.support.BeanDefinitionRegistry";

    private static final String BEAN_DEFINITION = "org.springframework.beans.factory.config.BeanDefinition";

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        if (!(beanFactory instanceof BeanDefinitionRegistry registry)) return null;
        if (!registry.containsBeanDefinition(ANNOTATION_PROCESSOR)) return null;
        if (!beanFactory.getBean(Environment.class).getProperty(ENABLED, Boolean.class, true)) return null;
        var listeners = scan(beanFactory);
        if (listeners == null) return null;
        if (listeners.isEmpty()) {
            var removed = removeConfiguration(beanFactory, registry);
            removeBeanDefinition(beanFactory, registry, ANNOTATION_PROCESSOR, removed);
            removeBeanDefinition(beanFactory, registry, ENDPOINT_REGISTRY, removed);
            if (!removed.isEmpty()) log.info("[dc-aot] 容器中无 @RedisListener，已移除监听器注解扫描基础设施：{}", removed);
            return null;
        }
        if (!beanFactory.getBean(Environment.class).getProperty(AotBeanSupport.SUBCLASS_REWRITE, Boolean.class, true)) {
            log.info("[dc-aot] 已关闭子类重写，保留 @RedisListener 运行期扫描");
            return null;
        }
        registry.removeBeanDefinition(ANNOTATION_PROCESSOR);
        log.info("[dc-aot] @RedisListener 方法 {} 个，已生成查表版处理器替换运行期扫描", listeners.size());
        return new Contribution(listeners);
    }

    @Override
    public int getOrder() {
        // 必须早于 BeanRegistrationsAotProcessor，否则 bean 注册代码已生成
        return Ordered.HIGHEST_PRECEDENCE;
    }

    /**
     * @return 每个带 {@code @RedisListener} 的方法；任一 bean 类型无法确定时返回 null
     */
    private static @Nullable List<ListenerMethod> scan(ConfigurableListableBeanFactory beanFactory) {
        var listeners = new ArrayList<ListenerMethod>();
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            Class<?> type;
            try {
                type = AotBeanSupport.resolveType(beanFactory, beanName);
            } catch (RuntimeException e) {
                log.debug("[dc-aot] 无法确定 bean 类型，保留 Redis 监听器注解扫描：{}", beanName, e);
                return null;
            }
            if (type == null) continue;
            // 必须用 Class 重载：ultimateTargetClass(Object) 走 instance.getClass()，传入 Class 会得到 java.lang.Class
            var targetClass = ClassUtils.getUserClass(type);
            if (!AnnotationUtils.isCandidateClass(targetClass, RedisListener.class)) continue;
            var methods = MethodIntrospector.selectMethods(targetClass,
                    (MethodIntrospector.MetadataLookup<Set<RedisListener>>) method -> {
                        var annotated = AnnotatedElementUtils.getMergedRepeatableAnnotations(method,
                                RedisListener.class, RedisListeners.class);
                        return annotated.isEmpty() ? null : annotated;
                    });
            for (Method method : methods.keySet()) {
                listeners.add(new ListenerMethod(beanName, method.getName(), method.getParameterTypes()));
            }
        }
        return listeners;
    }

    /**
     * 移除配置类自身与其 {@code @Bean} 方法产生的全部 bean 定义
     */
    private static List<String> removeConfiguration(ConfigurableListableBeanFactory beanFactory,
                                                    BeanDefinitionRegistry registry) {
        // 先收集再移除：工厂方法 bean 的声明类要在配置类 bean 定义还在时解析
        var toRemove = new ArrayList<String>();
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            if (AotBeanSupport.belongsToConfiguration(beanFactory, beanName, BOOTSTRAP_CONFIGURATION)) {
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

    private record ListenerMethod(String beanName, String methodName, Class<?>[] parameterTypes) {}

    private record Contribution(List<ListenerMethod> listeners) implements BeanFactoryInitializationAotContribution {

        @Override
        public void applyTo(GenerationContext generationContext, BeanFactoryInitializationCode initialization) {
            var files = generationContext.getGeneratedFiles();
            var dataType = GENERATED_PACKAGE + "." + DATA_SIMPLE_NAME;
            var processorType = GENERATED_PACKAGE + "." + PROCESSOR_SIMPLE_NAME;
            files.addSourceFile(dataType, dataSource(listeners));
            files.addSourceFile(processorType, processorSource());
            // initializer 生成在应用包下，必须用全限定名引用生成的类
            // 必须注册 bean 定义而非 singleton：endpoint 要等处理器的 SmartInitializingSingleton
            // 回调（registrar.afterPropertiesSet）才真正注册到端点注册表，registerSingleton 收不到该回调
            var method = initialization.getMethods().add("registerDcRedisListenerProcessor", builder -> builder
                    .addModifiers(Modifier.PUBLIC, Modifier.STATIC)
                    .addParameter(ConfigurableListableBeanFactory.class, BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE)
                    .addStatement("var definition = new $L($L.class)", ROOT_BEAN_DEFINITION, processorType)
                    .addStatement("definition.setRole($L.ROLE_INFRASTRUCTURE)", BEAN_DEFINITION)
                    // 方法引用实例化，避免 native-image 下依赖构造器反射
                    .addStatement("definition.setInstanceSupplier($L::new)", processorType)
                    .addStatement("(($L) $L).registerBeanDefinition($S, definition)",
                            BEAN_DEFINITION_REGISTRY, BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE, ANNOTATION_PROCESSOR));
            initialization.addInitializer(method.toMethodReference());
        }

        private static String dataSource(List<ListenerMethod> listeners) {
            var source = new StringBuilder();
            source.append("package ").append(GENERATED_PACKAGE).append(";\n\n")
                    .append("import java.util.List;\n")
                    .append("import java.util.Map;\n")
                    .append("import org.springframework.aot.generate.Generated;\n\n")
                    .append("/** 构建期生成：bean 名 → 带 @RedisListener 的方法。 */\n")
                    .append("@Generated\n")
                    .append("public final class ").append(DATA_SIMPLE_NAME).append(" {\n\n")
                    .append("    static final Map<String, List<MethodRef>> LISTENERS = Map.ofEntries(");
            var entries = new StringBuilder();
            for (var listener : listeners) {
                if (!entries.isEmpty()) entries.append(", ");
                entries.append("Map.entry(").append(quote(listener.beanName()))
                        .append(", List.of(new MethodRef(").append(quote(listener.methodName()))
                        .append(", new Class<?>[]{").append(joinTypes(listener.parameterTypes())).append("})))");
            }
            source.append(entries).append(");\n\n")
                    .append("    public record MethodRef(String methodName, Class<?>[] parameterTypes) {}\n\n")
                    .append("    private ").append(DATA_SIMPLE_NAME).append("() {\n    }\n}\n");
            return source.toString();
        }

        private static String processorSource() {
            return "package " + GENERATED_PACKAGE + ";\n\n"
                    + "import org.springframework.aop.framework.AopInfrastructureBean;\n"
                    + "import org.springframework.aop.framework.AopProxyUtils;\n"
                    + "import org.springframework.aot.generate.Generated;\n"
                    + "import org.springframework.core.annotation.AnnotatedElementUtils;\n"
                    + "import org.springframework.data.redis.annotation.RedisListener;\n"
                    + "import org.springframework.data.redis.annotation.RedisListenerAnnotationBeanPostProcessor;\n"
                    + "import org.springframework.data.redis.annotation.RedisListeners;\n"
                    + "import org.springframework.data.redis.config.RedisListenerEndpointRegistry;\n"
                    + "import org.springframework.data.redis.listener.RedisMessageListenerContainer;\n"
                    + "import org.springframework.util.ReflectionUtils;\n\n"
                    + "/** 构建期生成：按 bean 名查表定位 @RedisListener 方法，其余逻辑复用父类。 */\n"
                    + "@Generated\n"
                    + "public final class " + PROCESSOR_SIMPLE_NAME + " extends RedisListenerAnnotationBeanPostProcessor {\n\n"
                    + "    @Override\n"
                    + "    public Object postProcessAfterInitialization(Object bean, String beanName) {\n"
                    + "        var refs = " + DATA_SIMPLE_NAME + ".LISTENERS.get(beanName);\n"
                    + "        if (refs == null) {\n"
                    + "            return bean;\n"
                    + "        }\n"
                    + "        if (bean instanceof AopInfrastructureBean || bean instanceof RedisMessageListenerContainer\n"
                    + "                || bean instanceof RedisListenerEndpointRegistry) {\n"
                    + "            return bean;\n"
                    + "        }\n"
                    + "        var targetClass = AopProxyUtils.ultimateTargetClass(bean);\n"
                    + "        for (var ref : refs) {\n"
                    + "            var method = ReflectionUtils.findMethod(targetClass, ref.methodName(), ref.parameterTypes());\n"
                    + "            if (method == null) {\n"
                    + "                continue;\n"
                    + "            }\n"
                    + "            for (var listener : AnnotatedElementUtils.getMergedRepeatableAnnotations(method,\n"
                    + "                    RedisListener.class, RedisListeners.class)) {\n"
                    + "                processRedisListener(listener, method, bean);\n"
                    + "            }\n"
                    + "        }\n"
                    + "        return bean;\n"
                    + "    }\n}\n";
        }

        private static String joinTypes(Class<?>[] types) {
            var joined = new StringBuilder();
            for (var type : types) {
                if (!joined.isEmpty()) joined.append(", ");
                joined.append(type.getCanonicalName()).append(".class");
            }
            return joined.toString();
        }

        private static String quote(String value) {
            return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
        }
    }

}
