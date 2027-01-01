package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AotBeanSupport;
import io.github.dengchen2020.aot.exclude.support.AutoConfigurationExcludeKeys;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.Environment;
import org.springframework.core.env.MapPropertySource;

import java.lang.annotation.Annotation;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 构建期校验：自动配置被 {@link AutoConfigurationExcludeEnvironmentPostProcessor} 排除后，
 * 容器中存活的 bean 若仍依赖其提供的类型（第三方库内部依赖、动态获取等字节码扫描覆盖不到的场景），
 * process-aot 直接失败。
 *
 * @author xiaochen
 * @since 2026/12/10
 */
final class AutoConfigurationExcludeAotProcessor implements BeanFactoryInitializationAotProcessor {

    private static final Logger log = LoggerFactory.getLogger(AutoConfigurationExcludeAotProcessor.class);

    /** 可选依赖包装，不校验其类型实参。 */
    private static final Set<String> OPTIONAL_WRAPPERS = Set.of(
            "org.springframework.beans.factory.ObjectProvider",
            "org.springframework.beans.factory.ObjectFactory",
            "jakarta.inject.Provider",
            "javax.inject.Provider");

    /** 标识注入点的注解，按类名匹配以避免依赖 jakarta/javax 注解。 */
    private static final Set<String> INJECTION_ANNOTATIONS = Set.of(
            "org.springframework.beans.factory.annotation.Autowired",
            "jakarta.inject.Inject",
            "javax.inject.Inject",
            "jakarta.annotation.Resource",
            "javax.annotation.Resource");

    /** 声明注入点可空的注解，缺失对应 bean 时 Spring 传 null，不算强依赖。 */
    private static final Set<String> NULLABLE_ANNOTATIONS = Set.of(
            "org.jspecify.annotations.Nullable",
            "org.springframework.lang.Nullable",
            "jakarta.annotation.Nullable",
            "javax.annotation.Nullable",
            "org.jetbrains.annotations.Nullable");

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var owners = excludedTypes(beanFactory.getBean(Environment.class));
        if (owners.isEmpty()) return null;
        var conflicts = new LinkedHashSet<String>();
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            var definition = beanFactory.getBeanDefinition(beanName);
            var factoryMethod = AotBeanSupport.factoryMethod(beanFactory, beanName);
            if (factoryMethod != null) {
                var declaring = factoryMethod.getDeclaringClass();
                var parameters = factoryMethod.getGenericParameterTypes();
                var parameterAnnotations = factoryMethod.getParameterAnnotations();
                for (var i = 0; i < parameters.length; i++) {
                    if (isNullable(parameterAnnotations[i])) continue;
                    collect(parameters[i], owners,
                            location(beanName, declaring, "@Bean 方法 " + factoryMethod.getName() + " 参数 " + parameters[i].getTypeName()),
                            conflicts);
                }
            }
            Class<?> beanType;
            try {
                beanType = beanFactory.getType(beanName);
            } catch (RuntimeException e) {
                log.debug("[dc-aot] 无法确定 bean 类型，跳过排除校验：{}", beanName, e);
                continue;
            }
            if (beanType == null) continue;
            // 有工厂方法时实例由工厂方法创建，构造器参数由工厂方法显式传入，不是注入点
            var constructorInjected = factoryMethod == null && !hasFactoryMethod(definition);
            scanInjectionPoints(beanType, beanName, owners, conflicts, constructorInjected);
        }
        if (!conflicts.isEmpty()) {
            throw new IllegalStateException("[dc-aot] 自动配置排除校验失败，以下 bean 仍依赖已被排除的自动配置提供的类型：\n"
                    + String.join("\n", conflicts)
                    + "\n请在 " + AutoConfigurationExcludeKeys.KEEP + " 中保留对应自动配置，或移除这些依赖。");
        }
        return null;
    }

    /**
     * @return 被排除自动配置提供的类型 → 所属自动配置类
     */
    private static Map<String, String> excludedTypes(Environment environment) {
        if (!(environment instanceof ConfigurableEnvironment configurable)) return Map.of();
        var source = configurable.getPropertySources().get(AutoConfigurationExcludeKeys.SOURCE_NAME);
        if (!(source instanceof MapPropertySource mapSource)) return Map.of();
        var applied = mapSource.getProperty(AutoConfigurationExcludeKeys.APPLIED);
        if (!(applied instanceof Map<?, ?> exclusions)) return Map.of();
        var owners = new LinkedHashMap<String, String>();
        for (var entry : exclusions.entrySet()) {
            if (!(entry.getKey() instanceof String autoConfiguration) || !(entry.getValue() instanceof List<?> types)) continue;
            for (var type : types) {
                if (type instanceof String name) owners.putIfAbsent(name, autoConfiguration);
            }
        }
        return owners;
    }

    /**
     * 只扫描真实注入点：注入注解标注的非静态字段与方法，以及构造器参数。
     * <p>静态成员与普通业务方法参数都不是注入点，例如 {@code RestClient.create(RestTemplate)} 这类静态工厂方法；
     * 由工厂方法创建的 bean 其构造器参数也不是注入点。</p>
     */
    private static void scanInjectionPoints(Class<?> beanType, String beanName, Map<String, String> owners,
                                           Set<String> conflicts, boolean includeConstructors) {
        for (var type = beanType; type != null && type != Object.class && !type.getName().startsWith("java.");
             type = type.getSuperclass()) {
            for (var field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers()) || isOptional(field) || isNullable(field)) continue;
                if (hasInjectionAnnotation(field)) {
                    collect(field.getGenericType(), owners, location(beanName, type, "字段 " + field.getName()), conflicts);
                }
            }
            if (includeConstructors) {
                for (var constructor : type.getDeclaredConstructors()) {
                    if (isOptional(constructor)) continue;
                    var parameters = constructor.getGenericParameterTypes();
                    var parameterAnnotations = constructor.getParameterAnnotations();
                    for (var i = 0; i < parameters.length; i++) {
                        if (isNullable(parameterAnnotations[i])) continue;
                        collect(parameters[i], owners, location(beanName, type, "构造器参数 " + parameters[i].getTypeName()), conflicts);
                    }
                }
            }
            for (var method : type.getDeclaredMethods()) {
                if (Modifier.isStatic(method.getModifiers()) || method.isSynthetic() || method.isBridge()) continue;
                if (isOptional(method) || !hasInjectionAnnotation(method)) continue;
                var parameters = method.getGenericParameterTypes();
                var parameterAnnotations = method.getParameterAnnotations();
                for (var i = 0; i < parameters.length; i++) {
                    if (isNullable(parameterAnnotations[i])) continue;
                    collect(parameters[i], owners,
                            location(beanName, type, "方法 " + method.getName() + " 参数 " + parameters[i].getTypeName()), conflicts);
                }
            }
        }
    }

    private static boolean hasFactoryMethod(BeanDefinition definition) {
        if (!(definition instanceof AbstractBeanDefinition abstractDefinition)) return false;
        return abstractDefinition.getFactoryMethodName() != null || abstractDefinition.getInstanceSupplier() != null;
    }

    private static boolean hasInjectionAnnotation(AnnotatedElement element) {
        for (var annotation : element.getAnnotations()) {
            if (INJECTION_ANNOTATIONS.contains(annotation.annotationType().getName())) return true;
        }
        return false;
    }

    private static boolean isOptional(AnnotatedElement element) {
        var autowired = element.getAnnotation(Autowired.class);
        return autowired != null && !autowired.required();
    }

    private static boolean isNullable(AnnotatedElement element) {
        return isNullable(element.getAnnotations());
    }

    private static boolean isNullable(Annotation[] annotations) {
        for (var annotation : annotations) {
            if (NULLABLE_ANNOTATIONS.contains(annotation.annotationType().getName())) return true;
        }
        return false;
    }

    private static void collect(Type type, Map<String, String> owners, String location, Set<String> conflicts) {
        collect(type, owners, location, conflicts, newVisited());
    }

    private static void collect(Type type, Map<String, String> owners, String location, Set<String> conflicts,
                                Set<Type> visited) {
        // 自引用泛型（如 Enum<E extends Enum<E>>）会无限递归，按引用去重
        if (!visited.add(type)) return;
        if (type instanceof Class<?> clazz) {
            var componentType = clazz.getComponentType();
            if (componentType != null) {
                collect(componentType, owners, location, conflicts, visited);
                return;
            }
            var owner = owners.get(clazz.getName());
            if (owner != null) conflicts.add("  - " + location + "：" + clazz.getName() + " ← " + owner);
        } else if (type instanceof ParameterizedType parameterized) {
            var raw = parameterized.getRawType();
            if (raw instanceof Class<?> rawClass) {
                var owner = owners.get(rawClass.getName());
                if (owner != null) conflicts.add("  - " + location + "：" + rawClass.getName() + " ← " + owner);
                if (OPTIONAL_WRAPPERS.contains(rawClass.getName())) return;
            }
            for (var argument : parameterized.getActualTypeArguments()) {
                collect(argument, owners, location, conflicts, visited);
            }
        } else if (type instanceof GenericArrayType array) {
            collect(array.getGenericComponentType(), owners, location, conflicts, visited);
        } else if (type instanceof TypeVariable<?> variable) {
            for (var bound : variable.getBounds()) {
                collect(bound, owners, location, conflicts, visited);
            }
        } else if (type instanceof WildcardType wildcard) {
            for (var bound : wildcard.getUpperBounds()) {
                collect(bound, owners, location, conflicts, visited);
            }
            for (var bound : wildcard.getLowerBounds()) {
                collect(bound, owners, location, conflicts, visited);
            }
        }
    }

    private static Set<Type> newVisited() {
        // 按引用比较，避免自引用类型的 equals/hashCode 自身递归
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

    private static String location(String beanName, Class<?> type, String member) {
        return "bean '" + beanName + "'（" + type.getName() + "）" + member;
    }

}
