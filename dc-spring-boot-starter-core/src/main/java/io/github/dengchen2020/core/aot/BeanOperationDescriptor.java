package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.utils.bean.aot.BeanOperation.Kind;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.cglib.core.ReflectUtils;
import org.springframework.util.ClassUtils;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 仅构建期使用的属性匹配与可访问性校验。 */
@NullMarked
record BeanOperationDescriptor(Kind kind, Class<?> source, Class<?> target, List<Property> properties) {

    record Property(String name, Class<?> type, @Nullable Method getter, @Nullable Method setter) {}

    String packageName() {
        return (kind == Kind.NULL_PROPERTIES ? source : target).getPackageName();
    }

    /** 已知参数必须先独立校验，不能被其他参数的解析失败掩盖。 */
    static void validateTarget(Kind kind, Class<?> target) {
        if (kind == Kind.COPY && Record.class.isAssignableFrom(target)) {
            throw new IllegalArgumentException("copyProperties 目标是 Record，应使用 convertValue：" + target.getName());
        }
        if (kind == Kind.RECORD && !target.isRecord()) {
            throw new IllegalArgumentException("convertValue 目标必须是具体 Record 类型：" + target.getName());
        }
    }

    static void validateType(Class<?> type) {
        if (type.isPrimitive() || type.isArray() || type.isAnnotation() || type.isEnum()
                || type.isLocalClass() || type.isAnonymousClass() || type.isHidden()
                || type.getCanonicalName() == null || type.getPackageName().isEmpty()) {
            throw new IllegalArgumentException("无法生成 Bean 操作的类型：" + type.getName());
        }
        for (Class<?> enclosing = type; enclosing != null; enclosing = enclosing.getEnclosingClass()) {
            if (!Modifier.isPublic(enclosing.getModifiers())) {
                throw new IllegalArgumentException("Bean 操作类型及其外层类型必须可公开访问：" + type.getName());
            }
        }
    }

    static BeanOperationDescriptor create(Kind kind, Class<?> source, Class<?> target) {
        validateType(source);
        validateTarget(kind, target);
        if (kind != Kind.NULL_PROPERTIES) validateType(target);
        String packageName = (kind == Kind.NULL_PROPERTIES ? source : target).getPackageName();
        if (packageName.startsWith("java.")) throw new IllegalArgumentException("无法向 JDK 包生成 Bean 操作：" + packageName);
        var properties = new ArrayList<Property>();
        if (kind == Kind.NULL_PROPERTIES) {
            // 与 JVM 查询共用 Spring 属性发现规则（包括 Record accessor）。
            for (var pd : org.springframework.beans.BeanUtils.getPropertyDescriptors(source)) {
                var getter = pd.getReadMethod();
                if (getter == null || "class".equals(pd.getName())) continue;
                checkMethod(getter, packageName);
                properties.add(new Property(pd.getName(), getter.getReturnType(), getter, null));
            }
        } else {
            var getters = getters(source);
            if (kind == Kind.RECORD) {
                var components = target.getRecordComponents();
                var types = new Class<?>[components.length];
                for (int i = 0; i < components.length; i++) {
                    var component = components[i];
                    types[i] = component.getType();
                    var getter = compatibleGetter(getters.get(component.getName()), component.getType(), packageName);
                    checkSignatureType(component.getType(), packageName);
                    properties.add(new Property(component.getName(), component.getType(), getter, null));
                }
                try {
                    if (Modifier.isPrivate(target.getDeclaredConstructor(types).getModifiers())) {
                        throw new IllegalArgumentException("Record 规范构造器不可访问：" + target.getName());
                    }
                } catch (NoSuchMethodException e) {
                    throw new IllegalArgumentException("缺少 Record 规范构造器：" + target.getName(), e);
                }
            } else {
                var setters = target.isInterface() ? org.springframework.beans.BeanUtils.getPropertyDescriptors(target)
                        : ReflectUtils.getBeanSetters(target);
                for (var pd : setters) {
                    var setter = pd.getWriteMethod();
                    if (setter == null) continue;
                    var type = setter.getParameterTypes()[0];
                    var getter = compatibleGetter(getters.get(pd.getName()), type, packageName);
                    if (getter == null) continue;
                    checkMethod(setter, packageName);
                    checkSignatureType(type, packageName);
                    properties.add(new Property(pd.getName(), type, getter, setter));
                }
            }
        }
        return new BeanOperationDescriptor(kind, source, target, List.copyOf(properties));
    }

    private static Map<String, Method> getters(Class<?> source) {
        var getters = new LinkedHashMap<String, Method>();
        if (source.isRecord()) {
            for (var component : source.getRecordComponents()) getters.put(component.getName(), component.getAccessor());
        } else {
            var descriptors = source.isInterface() ? org.springframework.beans.BeanUtils.getPropertyDescriptors(source)
                    : ReflectUtils.getBeanGetters(source);
            for (var pd : descriptors) {
                if (pd.getReadMethod() != null) getters.put(pd.getName(), pd.getReadMethod());
            }
        }
        return getters;
    }

    private static @Nullable Method compatibleGetter(@Nullable Method getter, Class<?> target, String packageName) {
        if (getter == null) return null;
        Class<?> source = getter.getReturnType();
        if (!target.isAssignableFrom(source) && !(source.isPrimitive() && ClassUtils.resolvePrimitiveIfNecessary(source) == target)
                && !(target.isPrimitive() && ClassUtils.resolvePrimitiveIfNecessary(target) == source)
                && !isTextConvertible(source, target)) return null;
        checkMethod(getter, packageName);
        checkSignatureType(source, packageName);
        return getter;
    }

    /** 基本类型及其包装类与 String 互转。 */
    private static boolean isTextConvertible(Class<?> source, Class<?> target) {
        return (target == String.class && isPrimitiveOrWrapper(source))
                || (source == String.class && isPrimitiveOrWrapper(target));
    }

    private static boolean isPrimitiveOrWrapper(Class<?> type) {
        return type != void.class && type != Void.class && (type.isPrimitive() || ClassUtils.isPrimitiveWrapper(type));
    }

    private static void checkMethod(Method method, String packageName) {
        int modifiers = method.getModifiers();
        if (Modifier.isPrivate(modifiers) || (!Modifier.isPublic(modifiers)
                && !method.getDeclaringClass().getPackageName().equals(packageName))) {
            throw new IllegalArgumentException("Bean 操作所需方法不可访问：" + method);
        }
    }

    private static void checkSignatureType(Class<?> type, String packageName) {
        if (type.isPrimitive()) return;
        if (type.isArray()) {
            checkSignatureType(type.getComponentType(), packageName);
            return;
        }
        for (Class<?> enclosing = type; enclosing != null; enclosing = enclosing.getEnclosingClass()) {
            int modifiers = enclosing.getModifiers();
            if (enclosing.getCanonicalName() == null || Modifier.isPrivate(modifiers)
                    || (!Modifier.isPublic(modifiers) && !enclosing.getPackageName().equals(packageName))) {
                throw new IllegalArgumentException("Bean 属性签名类型不可访问：" + type.getName());
            }
        }
    }
}
