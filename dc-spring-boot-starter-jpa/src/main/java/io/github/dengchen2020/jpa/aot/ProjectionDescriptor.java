package io.github.dengchen2020.jpa.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * 投影类型信息，构建期据此生成零反射的投影工厂。
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
final class ProjectionDescriptor {

    /**
     * 装配方式
     */
    enum Kind {
        /**
         * record，通过规范构造器装配
         */
        RECORD,
        /**
         * JavaBean，通过无参构造器与 setter 装配
         */
        BEAN,
        /**
         * 构造器投影，为每个同包可见的构造器生成分支，运行期按表达式类型匹配
         */
        CONSTRUCTOR
    }

    /**
     * 投影参数
     *
     * @param name 参数名
     * @param type 参数类型
     * @param setter JavaBean setter，record 投影为 {@code null}
     */
    record Component(String name, Class<?> type, @Nullable Method setter) {
    }

    private final Class<?> type;

    private final Kind kind;

    private final List<List<Component>> constructors;

    private ProjectionDescriptor(Class<?> type, Kind kind, List<List<Component>> constructors) {
        this.type = type;
        this.kind = kind;
        this.constructors = constructors;
    }

    /**
     * 描述投影类型，无法生成时返回 {@code null}
     *
     * @param type 投影类型
     * @return 投影类型信息
     */
    static @Nullable ProjectionDescriptor of(Class<?> type) {
        if (unsupported(type)) return null;
        return type.isRecord() ? record(type) : bean(type);
    }

    /**
     * 描述构造器投影类型，收集所有同包可见构造器的参数，运行期按表达式类型匹配，无法生成时返回 {@code null}
     *
     * @param type 投影类型
     * @return 投影类型信息
     */
    static @Nullable ProjectionDescriptor constructor(Class<?> type) {
        if (unsupported(type)) return null;
        var constructors = new ArrayList<List<Component>>();
        for (var constructor : type.getDeclaredConstructors()) {
            if (constructor.isSynthetic() || Modifier.isPrivate(constructor.getModifiers())) continue;
            var parameters = constructor.getParameters();
            var components = new ArrayList<Component>(parameters.length);
            for (var parameter : parameters) {
                components.add(new Component(parameter.getName(), parameter.getType(), null));
            }
            constructors.add(List.copyOf(components));
        }
        if (constructors.isEmpty()) return null;
        constructors.sort(Comparator.<List<Component>>comparingInt(List::size).reversed());
        return new ProjectionDescriptor(type, Kind.CONSTRUCTOR, List.copyOf(constructors));
    }

    Class<?> type() {
        return type;
    }

    Kind kind() {
        return kind;
    }

    boolean isRecord() {
        return kind == Kind.RECORD;
    }

    /**
     * 参数最多的构造器（或 record 组件、JavaBean 属性）
     */
    List<Component> components() {
        return constructors.getFirst();
    }

    /**
     * 全部构造器的参数，record 与 JavaBean 只有一个
     */
    List<List<Component>> constructors() {
        return constructors;
    }

    /**
     * 生成的工厂需要与投影类型同包（访问包级私有成员），且注册表要跨包引用，因此要求 public 且可写出规范名
     */
    private static boolean unsupported(Class<?> type) {
        if (type.isPrimitive() || type.isArray() || type.isInterface() || type.isAnnotation() || type.isEnum()) return true;
        if (type.isLocalClass() || type.isAnonymousClass() || type.isHidden()) return true;
        if (!Modifier.isPublic(type.getModifiers()) || Modifier.isAbstract(type.getModifiers())) return true;
        return type.getCanonicalName() == null || type.getPackage() == null;
    }

    private static @Nullable ProjectionDescriptor record(Class<?> type) {
        var recordComponents = type.getRecordComponents();
        if (recordComponents == null) return null;
        var components = new ArrayList<Component>(recordComponents.length);
        for (var recordComponent : recordComponents) {
            components.add(new Component(recordComponent.getName(), recordComponent.getType(), null));
        }
        return new ProjectionDescriptor(type, Kind.RECORD, List.of(List.copyOf(components)));
    }

    private static @Nullable ProjectionDescriptor bean(Class<?> type) {
        try {
            if (Modifier.isPrivate(type.getDeclaredConstructor().getModifiers())) return null;
        } catch (NoSuchMethodException e) {
            return null;
        }
        PropertyDescriptor[] descriptors;
        try {
            descriptors = Introspector.getBeanInfo(type, Object.class).getPropertyDescriptors();
        } catch (IntrospectionException e) {
            return null;
        }
        var components = new LinkedHashMap<String, Component>();
        for (var descriptor : descriptors) {
            var setter = descriptor.getWriteMethod();
            if (setter == null || setter.getParameterCount() != 1) continue;
            components.putIfAbsent(descriptor.getName(),
                    new Component(descriptor.getName(), setter.getParameterTypes()[0], setter));
        }
        return new ProjectionDescriptor(type, Kind.BEAN, List.of(List.copyOf(components.values())));
    }
}
