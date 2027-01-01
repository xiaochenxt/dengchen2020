package io.github.dengchen2020.aot.aop.filter;

import io.github.dengchen2020.aot.DcBuildTimeClasses;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.Advisor;
import org.springframework.aop.framework.AbstractAdvisingBeanPostProcessor;
import org.springframework.aop.framework.AopProxyUtils;
import org.springframework.aop.support.AopUtils;
import org.springframework.aot.generate.GeneratedMethod;
import org.springframework.aot.generate.GenerationContext;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.aot.BeanFactoryInitializationCode;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanDefinitionHolder;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.javapoet.ClassName;
import org.springframework.stereotype.Component;
import org.springframework.util.ClassUtils;
import org.springframework.util.ReflectionUtils;

import javax.lang.model.element.Modifier;
import java.lang.reflect.Field;
import java.util.*;

/**
 * 构建期把"每个 advisor 对每个 bean 类型是否适用"整张表算出来，并生成运行时代码。
 * <p>
 * 生成一个持有数据的类 + 一个 BeanPostProcessor 注册器，由 initializer 在 refresh 之前
 * {@code beanFactory.registerSingleton(...)} 注册。
 * <p>
 * 运行期因此不需要任何资源文件、类名解析或注解判断——数据内联在生成代码里，判定只剩查表。
 * 任何 advisor（含库自带、含自定义注解如 {@code @Lock}）都会被自动覆盖，扩展零配置。
 * <p>
 * 真值来源是构建期的 {@code AopUtils.canApply}（{@code hasIntroductions} 两种取值任一为 true 即算适用，
 * 宁可多放行）；前提是构建期上下文与运行期一致，用"advisor 命中次数开/关比对"做过闸门验证。
 */
@Component
@NullMarked
class ClassFilterAotProcessor implements BeanFactoryInitializationAotProcessor {

    private static final Logger log = LoggerFactory.getLogger(ClassFilterAotProcessor.class);

    /**
     * 生成类与本类同包——包名动态取，改包名或迁库时自动跟随。
     */
    private static final String GENERATED_PACKAGE = ClassFilterAotProcessor.class.getPackageName();

    private static final String DATA_SIMPLE_NAME = "AopClassFilterData__Dc";

    private static final String REGISTRAR_SIMPLE_NAME = "AopClassFilterRegistrar__Dc";

    private static final ClassName DATA_CLASS = ClassName.get(GENERATED_PACKAGE, DATA_SIMPLE_NAME);

    private static final ClassName REGISTRAR_CLASS = ClassName.get(GENERATED_PACKAGE, REGISTRAR_SIMPLE_NAME);

    /**
     * 运行期生成的 JDK 代理会额外实现的接口（并继承 {@code java.lang.reflect.Proxy}），它们不是 bean 类型。
     * 纳入评估范围后，代理类的层级成员才全是"已知"的，才能走短路路径。
     * <p>
     * Spring 自带的三个标记接口（{@code SpringProxy} / {@code Advised} / {@code DecoratingProxy}）由
     * {@link AopProxyUtils#completeJdkProxyInterfaces} 现成补全，这里只列它不管的那些。
     */
    private static final List<String> RUNTIME_PROXY_INTERFACES = List.of(
            "java.lang.reflect.Proxy",
            "org.springframework.transaction.interceptor.TransactionalProxy",
            "org.springframework.orm.jpa.EntityManagerProxy",
            "org.springframework.orm.jpa.EntityManagerFactoryInfo",
            "org.hibernate.Session",
            "org.hibernate.SessionFactory",
            "org.hibernate.SharedSessionContract",
            "org.hibernate.query.QueryProducer");

    @Override
    public BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var known = collectTypes(beanFactory);
        Map<String, Set<String>> eligible = new LinkedHashMap<>();
        for (var entry : collectAdvisors(beanFactory).entrySet()) {
            var advisor = entry.getValue();
            Set<String> names = new LinkedHashSet<>();
            for (var type : known) {
                // 与 Spring 的 AopUtils.findAdvisorsThatCanApply 保持同语义（hasIntroductions=false）
                if (AopUtils.canApply(advisor, type)) {
                    names.add(type.getName());
                }
            }
            eligible.put(entry.getKey(), names);
        }
        Set<Class<?>> knownTypes = new LinkedHashSet<>();
        Set<String> knownNames = new LinkedHashSet<>();
        for (var type : known) {
            if (referenceable(type)) {
                knownTypes.add(type);
            } else {
                knownNames.add(type.getName());
            }
        }
        log.info("[aop-filter] known={} (types={}, names={}) advisors={}", known.size(), knownTypes.size(), knownNames.size(), eligible.size());
        eligible.forEach((beanName, names) -> log.info("[aop-filter] {} eligible={}", beanName, names.size()));
        return new Contribution(knownTypes, knownNames, eligible);
    }

    /**
     * 能否在生成代码里写成 {@code X.class} 字面量：必须是 public 顶级类，且所在包对生成类所在模块导出
     * （模块化项目下跨模块引用未导出包会编译失败）。绝大多数 bean 类型满足，存引用只占 4 字节。
     * <p>
     * classpath 模式下所有类型都在 unnamed module（全部导出），第三个条件恒为真，不改变当前行为。
     */
    private static boolean referenceable(Class<?> type) {
        return java.lang.reflect.Modifier.isPublic(type.getModifiers())
                && type.getEnclosingClass() == null
                && type.getModule().isExported(type.getPackageName(), ClassFilterAotProcessor.class.getModule());
    }

    /**
     * 所有可能被 {@code canApply} 问到的类型：bean 定义自身类型、FactoryBean 产品类型、inner bean 定义、
     * 已创建单例的**实际**类型（定义常声明接口而实例是具体子类），以及它们的父类链与传递接口。
     */
    private static Set<Class<?>> collectTypes(ConfigurableListableBeanFactory beanFactory) {
        Set<Class<?>> types = new LinkedHashSet<>();
        Set<BeanDefinition> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (var name : beanFactory.getBeanDefinitionNames()) {
            BeanDefinition definition;
            try {
                definition = beanFactory.getBeanDefinition(name);
            } catch (Exception e) {
                continue;
            }
            visit(definition, visited, types);
            try {
                var type = beanFactory.getType(name);
                if (type != null) {
                    types.addAll(ClassFilterSupport.hierarchy(type));
                }
            } catch (Exception e) {
                // 解析不到就当运行期未知，由 BakedClassFilter 委托原过滤器兜底
            }
        }
        for (var name : beanFactory.getSingletonNames()) {
            var bean = beanFactory.getSingleton(name);
            if (bean != null) {
                types.addAll(ClassFilterSupport.hierarchy(AopProxyUtils.ultimateTargetClass(bean)));
            }
        }
        for (var type : AopProxyUtils.completeJdkProxyInterfaces()) {
            types.addAll(ClassFilterSupport.hierarchy(type));
        }
        for (var name : RUNTIME_PROXY_INTERFACES) {
            try {
                types.addAll(ClassFilterSupport.hierarchy(ClassUtils.forName(name, ClassFilterAotProcessor.class.getClassLoader())));
            } catch (Exception e) {
                // 依赖缺失：跳过
            }
        }
        // lambda 类名带构建期 JVM 的地址（$$Lambda/0x...），每次构建都不同、运行期也匹配不上，进表只是白占字符串
        types.removeIf(type -> type.getName().contains("$$Lambda"));
        return types;
    }

    private static void visit(BeanDefinition definition, Set<BeanDefinition> visited, Set<Class<?>> types) {
        if (!visited.add(definition)) {
            return;
        }
        var type = definition.getResolvableType().resolve();
        if (type != null) {
            types.addAll(ClassFilterSupport.hierarchy(type));
        }
        for (var propertyValue : definition.getPropertyValues().getPropertyValues()) {
            visitValue(propertyValue.getValue(), visited, types);
        }
        var arguments = definition.getConstructorArgumentValues();
        for (var holder : arguments.getIndexedArgumentValues().values()) {
            visitValue(holder.getValue(), visited, types);
        }
        for (var holder : arguments.getGenericArgumentValues()) {
            visitValue(holder.getValue(), visited, types);
        }
    }

    private static void visitValue(@Nullable Object value, Set<BeanDefinition> visited, Set<Class<?>> types) {
        if (value instanceof BeanDefinition definition) {
            visit(definition, visited, types);
        } else if (value instanceof BeanDefinitionHolder holder) {
            visit(holder.getBeanDefinition(), visited, types);
        } else if (value instanceof Iterable<?> iterable) {
            iterable.forEach(element -> visitValue(element, visited, types));
        } else if (value instanceof Map<?, ?> map) {
            map.values().forEach(element -> visitValue(element, visited, types));
        } else if (value instanceof Object[] array) {
            for (Object element : array) {
                visitValue(element, visited, types);
            }
        }
    }

    /**
     * 容器里所有 advisor：独立 advisor bean 按自己的 bean 名，BPP 自带的按 BPP 的 bean 名。
     */
    private static Map<String, Advisor> collectAdvisors(ConfigurableListableBeanFactory beanFactory) {
        Map<String, Advisor> advisors = new LinkedHashMap<>();
        for (var name : beanFactory.getBeanNamesForType(Advisor.class, true, false)) {
            try {
                advisors.put(name, beanFactory.getBean(name, Advisor.class));
            } catch (Exception e) {
                // 拿不到实例就跳过，运行期不装过滤器，行为与原来一致
            }
        }
        var field = ReflectionUtils.findField(AbstractAdvisingBeanPostProcessor.class, "advisor");
        if (field != null) {
            ReflectionUtils.makeAccessible(field);
            for (var name : beanFactory.getBeanNamesForType(AbstractAdvisingBeanPostProcessor.class, true, false)) {
                try {
                    var advisor = ReflectionUtils.getField(field, beanFactory.getBean(name));
                    if (advisor instanceof Advisor candidate) {
                        advisors.put(name, candidate);
                    }
                } catch (Exception e) {
                    // 同上
                }
            }
        }
        return advisors;
    }

    private record Contribution(Set<Class<?>> knownTypes, Set<String> knownNames, Map<String, Set<String>> eligible)
            implements BeanFactoryInitializationAotContribution {

        @Override
        public void applyTo(GenerationContext generationContext, BeanFactoryInitializationCode beanFactoryInitializationCode) {
            generationContext.getGeneratedFiles().addSourceFile(DATA_CLASS.toString(), dataSource(knownTypes, knownNames, eligible));
            generationContext.getGeneratedFiles().addSourceFile(REGISTRAR_CLASS.toString(), registrarSource());
            // 生成类名清单，交给 DcFeature 在镜像构建期精确初始化
            generationContext.getGeneratedFiles().addResourceFile(DcBuildTimeClasses.AOP, DATA_CLASS + "\n" + REGISTRAR_CLASS + "\n");
            // 运行期 ClassFilterSupport 要反射读 BPP 的 advisor 字段
            generationContext.getRuntimeHints().reflection().registerField(advisorField());
            GeneratedMethod method = beanFactoryInitializationCode.getMethods().add("registerAopClassFilters", builder -> builder
                    .addModifiers(Modifier.PUBLIC, Modifier.STATIC)
                    .addParameter(ConfigurableListableBeanFactory.class, BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE)
                    .addStatement("$L.registerSingleton($S, new $T())",
                            BeanFactoryInitializationCode.BEAN_FACTORY_VARIABLE, REGISTRAR_SIMPLE_NAME, REGISTRAR_CLASS));
            beanFactoryInitializationCode.addInitializer(method.toMethodReference());
        }

        private static Field advisorField() {
            Field field = ReflectionUtils.findField(AbstractAdvisingBeanPostProcessor.class, "advisor");
            if (field == null) {
                throw new IllegalStateException("AbstractAdvisingBeanPostProcessor.advisor 字段不存在");
            }
            return field;
        }

        private static String dataSource(Set<Class<?>> knownTypes, Set<String> knownNames, Map<String, Set<String>> eligible) {
            var source = new StringBuilder();
            source.append("package ").append(GENERATED_PACKAGE).append(";\n\n")
                    .append("import java.util.Map;\nimport java.util.Set;\n")
                    .append("import org.springframework.aot.generate.Generated;\n\n")
                    .append("/** 构建期生成：评估过的类型，以及每个 advisor bean 名对应的适用类型名。 */\n")
                    .append("@Generated\n")
                    .append("public final class ").append(DATA_SIMPLE_NAME).append(" {\n\n")
                    .append("    static final Set<Class<?>> KNOWN_TYPES = Set.of(").append(joinTypes(knownTypes)).append(");\n\n")
                    .append("    static final Set<String> KNOWN_NAMES = Set.of(").append(join(knownNames)).append(");\n\n")
                    .append("    static final Map<String, Set<String>> ELIGIBLE = Map.ofEntries(");
            var entries = new StringBuilder();
            eligible.forEach((beanName, names) -> {
                if (!entries.isEmpty()) {
                    entries.append(", ");
                }
                entries.append("Map.entry(").append(quote(beanName)).append(", Set.of(").append(join(names)).append("))");
            });
            source.append(entries).append(");\n\n")
                    .append("    private ").append(DATA_SIMPLE_NAME).append("() {\n    }\n}\n");
            return source.toString();
        }

        private static String registrarSource() {
            return "package " + GENERATED_PACKAGE + ";\n\n"
                    + "import java.util.Set;\n"
                    + "import org.springframework.aot.generate.Generated;\n"
                    + "import org.springframework.beans.factory.config.BeanPostProcessor;\n"
                    + "import org.springframework.context.ApplicationListener;\n"
                    + "import org.springframework.context.event.ContextRefreshedEvent;\n"
                    + "import org.springframework.core.Ordered;\n"
                    + "import org.springframework.core.PriorityOrdered;\n\n"
                    + "/** 构建期生成：按 bean 名给 advisor 装上构建期算好的类级过滤器，并在启动完成后释放决策缓存。 */\n"
                    + "@Generated\n"
                    + "public final class " + REGISTRAR_SIMPLE_NAME + "\n"
                    + "        implements BeanPostProcessor, PriorityOrdered, ApplicationListener<ContextRefreshedEvent> {\n\n"
                    + "    @Override\n"
                    + "    public int getOrder() {\n"
                    + "        return Ordered.HIGHEST_PRECEDENCE;\n"
                    + "    }\n\n"
                    + "    @Override\n"
                    + "    public Object postProcessAfterInitialization(Object bean, String beanName) {\n"
                    + "        Set<String> eligible = " + DATA_SIMPLE_NAME + ".ELIGIBLE.get(beanName);\n"
                    + "        if (eligible != null) {\n"
                    + "            ClassFilterSupport.install(bean, " + DATA_SIMPLE_NAME + ".KNOWN_TYPES, "
                    + DATA_SIMPLE_NAME + ".KNOWN_NAMES, eligible);\n"
                    + "        }\n"
                    + "        return bean;\n"
                    + "    }\n\n"
                    + "    @Override\n"
                    + "    public void onApplicationEvent(ContextRefreshedEvent event) {\n"
                    + "        ClassFilterSupport.releaseCaches();\n"
                    + "    }\n}\n";
        }

        private static String join(Set<String> names) {
            var joined = new StringBuilder();
            for (var name : names) {
                if (!joined.isEmpty()) {
                    joined.append(", ");
                }
                joined.append(quote(name));
            }
            return joined.toString();
        }

        private static String joinTypes(Set<Class<?>> types) {
            var joined = new StringBuilder();
            for (var type : types) {
                if (!joined.isEmpty()) {
                    joined.append(", ");
                }
                joined.append(type.getName()).append(".class");
            }
            return joined.toString();
        }

        private static String quote(String value) {
            return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"") + '"';
        }
    }
}
