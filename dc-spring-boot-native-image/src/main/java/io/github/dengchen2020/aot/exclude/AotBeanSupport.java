package io.github.dengchen2020.aot.exclude;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.beans.factory.support.AbstractBeanDefinition;
import org.springframework.beans.factory.support.RootBeanDefinition;
import org.springframework.boot.context.properties.source.ConfigurationPropertyName;
import org.springframework.boot.context.properties.source.ConfigurationPropertySources;
import org.springframework.boot.context.properties.source.IterableConfigurationPropertySource;
import org.springframework.core.env.Environment;
import org.springframework.util.ClassUtils;

import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

/**
 * 构建期 bean 定义与类型反射扫描的公共支持。
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
final class AotBeanSupport {

    /** 标识注入点的注解，按类名匹配以避免依赖 jakarta/javax 注解。 */
    private static final Set<String> INJECTION_ANNOTATIONS = Set.of(
            "org.springframework.beans.factory.annotation.Autowired",
            "jakarta.inject.Inject",
            "javax.inject.Inject",
            "jakarta.annotation.Resource",
            "javax.annotation.Resource");

    private AotBeanSupport() {}

    /**
     * @return bean 定义声明的工厂方法，无法定位时返回 null
     */
    static @Nullable Method factoryMethod(ConfigurableListableBeanFactory beanFactory, String beanName) {
        var definition = beanFactory.getBeanDefinition(beanName);
        if (definition instanceof RootBeanDefinition root) {
            var resolved = root.getResolvedFactoryMethod();
            if (resolved != null) return resolved;
        }
        if (!(definition instanceof AbstractBeanDefinition abstractDefinition)) return null;
        var name = abstractDefinition.getFactoryMethodName();
        if (name == null) return null;
        var declaringClass = resolveDeclaringClass(beanFactory, abstractDefinition);
        if (declaringClass == null) return null;
        // 配置类可能被 CGLIB 增强，方法声明在用户类上
        for (var method : ClassUtils.getUserClass(declaringClass).getDeclaredMethods()) {
            if (method.getName().equals(name)) return method;
        }
        return null;
    }

    /**
     * 工厂方法可能声明在 {@code factoryBeanName} 指向的配置类上，此时 bean 定义的 beanClass 是返回类型
     */
    private static @Nullable Class<?> resolveDeclaringClass(ConfigurableListableBeanFactory beanFactory,
                                                             AbstractBeanDefinition definition) {
        var factoryBeanName = definition.getFactoryBeanName();
        if (factoryBeanName != null) {
            try {
                if (beanFactory.getBeanDefinition(factoryBeanName) instanceof AbstractBeanDefinition factoryDefinition) {
                    var factoryClass = resolveBeanClass(factoryDefinition);
                    if (factoryClass != null) return factoryClass;
                }
            } catch (RuntimeException ignored) {
                // 工厂 bean 定义不可用时退回 beanClass
            }
        }
        return resolveBeanClass(definition);
    }

    /**
     * bean 定义可能只有类名字符串，尚未解析成 Class
     */
    private static @Nullable Class<?> resolveBeanClass(AbstractBeanDefinition definition) {
        if (definition.hasBeanClass()) return definition.getBeanClass();
        var className = definition.getBeanClassName();
        if (className == null) return null;
        try {
            return ClassUtils.forName(className, ClassUtils.getDefaultClassLoader());
        } catch (ClassNotFoundException | LinkageError e) {
            return null;
        }
    }

    /**
     * @return 容器中所有 bean 定义的类型，任一类型无法确定时返回 null
     */
    static @Nullable List<Class<?>> beanTypes(ConfigurableListableBeanFactory beanFactory, Logger log, String reason) {
        var types = new ArrayList<Class<?>>();
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            try {
                var type = beanFactory.getType(beanName);
                if (type != null) types.add(type);
            } catch (RuntimeException e) {
                log.debug("[dc-aot] 无法确定 bean 类型，{}：{}", reason, beanName, e);
                return null;
            }
        }
        return types;
    }

    /**
     * @return 类型自身、父类链与所有接口声明的方法
     */
    static List<Method> allMethods(Class<?> type) {
        var methods = new ArrayList<Method>();
        for (var current = type; current != null && current != Object.class; current = current.getSuperclass()) {
            methods.addAll(Arrays.asList(current.getDeclaredMethods()));
        }
        for (var anInterface : ClassUtils.getAllInterfacesForClass(type)) {
            methods.addAll(Arrays.asList(anInterface.getMethods()));
        }
        return methods;
    }

    /**
     * @return 给定属性前缀下是否存在任何配置，覆盖配置文件、系统属性与环境变量
     */
    static boolean isAnyPropertyConfigured(Environment environment, List<String> propertyPrefixes) {
        var prefixes = propertyPrefixes.stream().map(ConfigurationPropertyName::of).toList();
        for (var source : ConfigurationPropertySources.get(environment)) {
            if (!(source instanceof IterableConfigurationPropertySource iterable)) continue;
            for (var name : iterable) {
                for (var prefix : prefixes) {
                    if (prefix.isAncestorOf(name)) return true;
                }
            }
        }
        return false;
    }

    /**
     * @return bean 定义声明了工厂方法（实例不由 Spring 构造器注入）
     */
    static boolean hasFactoryMethod(BeanDefinition definition) {
        if (!(definition instanceof AbstractBeanDefinition abstractDefinition)) return false;
        return abstractDefinition.getFactoryMethodName() != null || abstractDefinition.getInstanceSupplier() != null;
    }

    /**
     * 清理其它 bean 定义上对已移除 bean 的 {@code dependsOn} 引用
     */
    static void removeDependsOn(ConfigurableListableBeanFactory beanFactory, String removedBeanName) {
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            var definition = beanFactory.getBeanDefinition(beanName);
            var dependsOn = definition.getDependsOn();
            if (dependsOn == null) continue;
            var remaining = Arrays.stream(dependsOn).filter(name -> !name.equals(removedBeanName)).toArray(String[]::new);
            if (remaining.length == dependsOn.length) continue;
            definition.setDependsOn(remaining);
            // AOT 生成代码读的是合并定义，refresh 期间已缓存了旧值，必须同步修改
            try {
                beanFactory.getMergedBeanDefinition(beanName).setDependsOn(remaining);
            } catch (NoSuchBeanDefinitionException ignored) {
                // 定义已不存在时忽略
            }
        }
    }

    static boolean hasInjectionAnnotation(AnnotatedElement element) {
        for (var annotation : element.getAnnotations()) {
            if (INJECTION_ANNOTATIONS.contains(annotation.annotationType().getName())) return true;
        }
        return false;
    }

    /**
     * 扫描容器中所有 bean 定义的注入点，判断是否有引用给定类型。
     * <p>注入点包括工厂方法参数、构造器参数（仅当实例由 Spring 构造器注入）以及注入注解标注的非静态字段与方法参数；
     * bean 类型无法确定时保守视为有引用。</p>
     *
     * @return 是否有注入点引用了该类型
     */
    static boolean isTypeReferenced(ConfigurableListableBeanFactory beanFactory, String typeName) {
        for (var beanName : beanFactory.getBeanDefinitionNames()) {
            var definition = beanFactory.getBeanDefinition(beanName);
            var factoryMethod = factoryMethod(beanFactory, beanName);
            if (factoryMethod != null) {
                for (var parameter : factoryMethod.getGenericParameterTypes()) {
                    if (references(parameter, typeName, newVisited())) return true;
                }
            }
            Class<?> beanType;
            try {
                beanType = beanFactory.getType(beanName);
            } catch (RuntimeException e) {
                return true;
            }
            if (beanType == null) continue;
            if (factoryMethod == null && !hasFactoryMethod(definition)) {
                for (var constructor : beanType.getDeclaredConstructors()) {
                    for (var parameter : constructor.getGenericParameterTypes()) {
                        if (references(parameter, typeName, newVisited())) return true;
                    }
                }
            }
            for (var current = beanType; current != null && current != Object.class; current = current.getSuperclass()) {
                for (var field : current.getDeclaredFields()) {
                    if (!Modifier.isStatic(field.getModifiers()) && hasInjectionAnnotation(field)
                            && references(field.getGenericType(), typeName, newVisited())) {
                        return true;
                    }
                }
                for (var method : current.getDeclaredMethods()) {
                    if (Modifier.isStatic(method.getModifiers()) || method.isSynthetic() || method.isBridge()) continue;
                    if (!hasInjectionAnnotation(method)) continue;
                    for (var parameter : method.getGenericParameterTypes()) {
                        if (references(parameter, typeName, newVisited())) return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * @return 类型（含泛型实参、数组元素、类型变量边界、通配符边界）是否引用了给定类型名
     */
    private static boolean references(Type type, String typeName, Set<Type> visited) {
        // 自引用泛型（如 Enum<E extends Enum<E>>）会无限递归，按引用去重
        if (!visited.add(type)) return false;
        if (type instanceof Class<?> clazz) {
            var componentType = clazz.getComponentType();
            return componentType != null ? references(componentType, typeName, visited) : clazz.getName().equals(typeName);
        }
        if (type instanceof ParameterizedType parameterized) {
            if (parameterized.getRawType() instanceof Class<?> rawClass && rawClass.getName().equals(typeName)) return true;
            for (var argument : parameterized.getActualTypeArguments()) {
                if (references(argument, typeName, visited)) return true;
            }
            return false;
        }
        if (type instanceof GenericArrayType array) return references(array.getGenericComponentType(), typeName, visited);
        if (type instanceof TypeVariable<?> variable) {
            for (var bound : variable.getBounds()) {
                if (references(bound, typeName, visited)) return true;
            }
            return false;
        }
        if (type instanceof WildcardType wildcard) {
            for (var bound : wildcard.getUpperBounds()) {
                if (references(bound, typeName, visited)) return true;
            }
            for (var bound : wildcard.getLowerBounds()) {
                if (references(bound, typeName, visited)) return true;
            }
        }
        return false;
    }

    private static Set<Type> newVisited() {
        // 按引用比较，避免自引用类型的 equals/hashCode 自身递归
        return Collections.newSetFromMap(new IdentityHashMap<>());
    }

}
