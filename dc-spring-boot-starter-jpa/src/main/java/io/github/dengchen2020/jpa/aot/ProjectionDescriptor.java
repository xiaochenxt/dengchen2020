package io.github.dengchen2020.jpa.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.beans.IntrospectionException;
import java.beans.Introspector;
import java.beans.PropertyDescriptor;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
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
        BEAN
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

    private final List<Component> components;

    private ProjectionDescriptor(Class<?> type, Kind kind, List<Component> components) {
        this.type = type;
        this.kind = kind;
        this.components = components;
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

    Class<?> type() {
        return type;
    }

    Kind kind() {
        return kind;
    }

    boolean isRecord() {
        return kind == Kind.RECORD;
    }

    List<Component> components() {
        return components;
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
        return new ProjectionDescriptor(type, Kind.RECORD, List.copyOf(components));
    }

    private static @Nullable ProjectionDescriptor bean(Class<?> type) {
        try {
            if (!Modifier.isPublic(type.getDeclaredConstructor().getModifiers())) return null;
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
        return new ProjectionDescriptor(type, Kind.BEAN, List.copyOf(components.values()));
    }
}
