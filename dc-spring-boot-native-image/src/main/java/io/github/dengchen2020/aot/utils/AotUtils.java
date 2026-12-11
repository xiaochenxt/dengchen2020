package io.github.dengchen2020.aot.utils;

import org.springframework.aot.hint.*;

import java.io.Serializable;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * 基于spring的aot处理操作简化工具
 * @author xiaochen
 * @since 2025/5/27
 */
public class AotUtils extends CollectUtils {

    private final RuntimeHints hints;

    public static AotUtils newInstance(RuntimeHints hints, ClassLoader classLoader) {
        return new AotUtils(hints, classLoader);
    }

    public AotUtils(RuntimeHints hints, ClassLoader classLoader) {
        super(classLoader);
        this.hints = hints;
    }

    public RuntimeHints hints() {
        return hints;
    }

    public ClassLoader classLoader() {
        return classLoader;
    }

    public static final BindingReflectionHintsRegistrar REGISTRAR = new BindingReflectionHintsRegistrar();

    /**
     * 获取原始的反射提示Map对象
     */
    @SuppressWarnings("unchecked")
    public Map<TypeReference, TypeHint.Builder> getRawReflectionHints(){
        try {
            var typesField = ReflectionHints.class.getDeclaredField("types");
            typesField.setAccessible(true);
            return (Map<TypeReference, TypeHint.Builder>) typesField.get(hints.reflection());
        } catch (Throwable e) {
            System.err.println("org.springframework.aot.hint.ReflectionHints types field access failed: " + e);
            return null;
        }
    }

    /**
     * 反射访问 {@link ProxyHints} 内部的 JDK 代理集合，用于移除已排除自动配置注册的代理提示。
     */
    @SuppressWarnings("unchecked")
    public Set<JdkProxyHint> getRawJdkProxies() {
        try {
            var proxiesField = ProxyHints.class.getDeclaredField("jdkProxies");
            proxiesField.setAccessible(true);
            return (Set<JdkProxyHint>) proxiesField.get(hints.proxies());
        } catch (Throwable e) {
            System.err.println("org.springframework.aot.hint.ProxyHints jdkProxies field access failed: " + e);
            return Set.of();
        }
    }

    public void registerPattern(String... resources) {
        for (String resource : resources) {
            hints.resources().registerPattern(resource);
        }
    }

    public void registerPattern(TypeReference typeReference, String... resources) {
        for (String resource : resources) {
            hints.resources().registerPattern(builder -> builder.includes(typeReference, resource));
        }
    }

    public void registerReflectionIfPresent(UnaryOperator<TypeHint.Builder> builderUnaryOperator, String... classes) {
        for (String clazz : classes) {
            try {
                var clz = loadClass(clazz);
                if (clz != null) {
                    hints.reflection().registerType(clz, builderUnaryOperator::apply);
                }
            } catch (LinkageError ignored) {}
        }
    }

    public void registerReflectionIfPresent(String... classes) {
        for (String clazz : classes) {
            try {
                var clz = loadClass(clazz);
                if (clz != null) {
                    REGISTRAR.registerReflectionHints(hints.reflection(), clz);
                }
            } catch (LinkageError ignored) {}
        }
    }

    public void registerReflection(UnaryOperator<TypeHint.Builder> builderUnaryOperator, Collection<Class<?>> classes) {
        for (Class<?> clazz : classes) {
            try {
                hints.reflection().registerType(clazz, builderUnaryOperator::apply);
            } catch (LinkageError ignored) {}
        }
    }

    public void registerReflection(UnaryOperator<TypeHint.Builder> builderUnaryOperator, Class<?>... classes) {
        for (Class<?> clazz : classes) {
            try {
                hints.reflection().registerType(clazz, builderUnaryOperator::apply);
            } catch (LinkageError ignored) {}
        }
    }

    public void registerReflection(UnaryOperator<TypeHint.Builder> builderUnaryOperator, String... classes) {
        for (var clazz : toClassArray(classes)) {
            try {
                hints.reflection().registerType(clazz, builderUnaryOperator::apply);
            } catch (LinkageError ignored) {}
        }
    }

    public void registerReflection(Class<?>... classes) {
        for (Class<?> clazz : classes) {
            try {
                REGISTRAR.registerReflectionHints(hints.reflection(), clazz);
            } catch (LinkageError ignored) {}
        }
    }

    public void registerReflection(Collection<Class<?>> classes) {
        for (Class<?> clazz : classes) {
            try {
                REGISTRAR.registerReflectionHints(hints.reflection(), clazz);
            } catch (LinkageError ignored) {}
        }
    }

    public void registerReflection(String... classes) {
        for (var clazz : toClassArray(classes)) {
            try {
                REGISTRAR.registerReflectionHints(hints.reflection(), clazz);
            } catch (LinkageError ignored) {}
        }
    }

    public final void registerSerializable(Class<?>... classes) {
        for (var c : classes) {
            if (!Serializable.class.isAssignableFrom(c) || c.getCanonicalName() == null) continue;
            hints.reflection().registerType(c, builder -> builder.withJavaSerialization(true));
        }
    }

    public void registerSerializable(TypeReference onReachableType, Collection<Class<?>> classes) {
        for (Class<?> c : classes) {
            if (!Serializable.class.isAssignableFrom(c) || c.getCanonicalName() == null) continue;
            hints.reflection().registerType(c, builder -> builder.onReachableType(onReachableType).withJavaSerialization(true));
        }
    }

    public void registerSerializable(TypeReference onReachableType, Class<?>... classes) {
        for (Class<?> c : classes) {
            if (!Serializable.class.isAssignableFrom(c) || c.getCanonicalName() == null) continue;
            hints.reflection().registerType(c, builder -> builder.onReachableType(onReachableType).withJavaSerialization(true));
        }
    }

    public void registerSerializable(TypeReference onReachableType, String... classes) {
        for (String cs : classes) {
            try {
                Class<?> c = classLoader.loadClass(cs);
                if (!Serializable.class.isAssignableFrom(c) || c.getCanonicalName() == null) continue;
                hints.reflection().registerType(c, builder -> builder.onReachableType(onReachableType).withJavaSerialization(true));
            } catch (ClassNotFoundException ignored) {}
        }
    }

    /**
     * Spring7.0.6开始支持（SpringBoot4.0.4）
     * @param classes
     */
    public void registerLambda(Class<?>... classes) {
        for (Class<?> c : classes) {
            for (var declaredMethod : c.getDeclaredMethods()) {
                if (declaredMethod.getName().contains("$deserializeLambda$")) {
                    hints.reflection().registerLambda(c, builder -> builder.onReachableType(c));
                    break;
                }
            }
        }
    }

    public void runWithIgnoreIllegalArgument(Runnable runnable) {
        try {
            runnable.run();
        } catch (IllegalArgumentException ignored) {}
    }

}
