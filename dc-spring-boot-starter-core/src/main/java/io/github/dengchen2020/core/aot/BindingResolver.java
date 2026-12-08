package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.aot.utils.AotUtils;
import io.github.dengchen2020.core.aot.BindingCallScanner.CallSite;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.asm.ClassReader;
import org.springframework.asm.ClassVisitor;
import org.springframework.asm.Opcodes;
import org.springframework.asm.Type;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.util.ClassUtils;

import java.io.IOException;
import java.util.*;

/**
 * 将 {@link BindingCallScanner} 的调用点解析为需要注册绑定反射提示的类型。
 * <p>调用点类型必须能静态确定，否则构建期直接报错；JDK 类型由 Jackson 内建处理，直接排除。</p>
 */
@NullMarked
final class BindingResolver {

    private static final Logger log = LoggerFactory.getLogger(BindingResolver.class);

    /** 泛型引用匿名类允许的父类。 */
    private static final Set<String> REFERENCE_TYPES = Set.of(
            "tools/jackson/core/type/TypeReference",
            "org/springframework/core/ParameterizedTypeReference");

    private BindingResolver() {}

    static Set<Class<?>> resolve(List<CallSite> calls, ClassLoader loader, String label) {
        var types = new LinkedHashSet<Class<?>>();
        for (var call : calls) {
            if (call.source() != null) resolveSource(call, call.source(), loader, types, label);
            if (call.classTarget() != null) resolveClassTarget(call, call.classTarget(), loader, types, label);
            if (call.reference() != null) resolveReference(call, call.reference(), loader, types, label);
        }
        return types;
    }

    private static void resolveSource(CallSite call, String descriptor, ClassLoader loader, Set<Class<?>> types,
                                      String label) {
        if (BindingCallScanner.UNRESOLVED.equals(descriptor)) {
            throw unresolved(call, label, "序列化源类型无法静态确定，必须使用可静态推断的实际类型（如 () -> user、具体类型的形参或局部变量）");
        }
        var type = elementType(Type.getType(descriptor));
        if (type == null) return; // 基本类型由 Jackson 内建处理
        var source = load(type.getClassName(), loader, call, label);
        if (source == Object.class) {
            throw unresolved(call, label, "序列化源类型 java.lang.Object 不是具体类型，无法确定实际类型");
        }
        if (JacksonJdkTypes.isBuiltIn(source)) return; // JDK 与树模型由 Jackson 内建处理
        if (Collection.class.isAssignableFrom(source) || Map.class.isAssignableFrom(source)) {
            log.warn("[{}] {}：序列化源类型 {} 的元素类型已被擦除，未注册元素类型反射提示",
                    label, call.location(), source.getName());
            return;
        }
        if (source.isInterface() || java.lang.reflect.Modifier.isAbstract(source.getModifiers())) {
            throw unresolved(call, label, "序列化源类型 " + source.getName() + " 不是具体类型，无法确定实际类型");
        }
        types.add(source);
    }

    private static void resolveClassTarget(CallSite call, String descriptor, ClassLoader loader, Set<Class<?>> types,
                                           String label) {
        if (BindingCallScanner.UNRESOLVED.equals(descriptor)) {
            throw unresolved(call, label, "反序列化目标类型无法静态确定，必须直接传入类字面量（如 User.class）");
        }
        var type = elementType(Type.getType(descriptor));
        if (type == null) return; // 基本类型由 Jackson 内建处理
        var target = load(type.getClassName(), loader, call, label);
        if (!JacksonJdkTypes.isBuiltIn(target)) types.add(target);
    }

    private static void resolveReference(CallSite call, String internalName, ClassLoader loader, Set<Class<?>> types,
                                         String label) {
        if (BindingCallScanner.UNRESOLVED.equals(internalName)) {
            throw unresolved(call, label, "泛型引用无法静态确定，必须就地 new TypeReference/ParameterizedTypeReference<具体类型>() {}");
        }
        var header = new ClassHeader();
        try (var in = loader.getResourceAsStream(internalName + ".class")) {
            if (in == null) throw unresolved(call, label, "无法读取 " + internalName + " 的字节码");
            new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public void visit(int version, int access, String name, @Nullable String classSignature,
                                  @Nullable String superClass, String @Nullable [] interfaces) {
                    header.signature = classSignature;
                    header.superName = superClass;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        } catch (IOException e) {
            throw new IllegalStateException("读取 " + internalName + " 的字节码失败：" + e.getMessage(), e);
        }
        var classSignature = header.signature;
        if (classSignature == null || !REFERENCE_TYPES.contains(header.superName)) {
            throw unresolved(call, label, internalName + " 未声明泛型引用的具体泛型参数");
        }
        var parsed = parseSignature(classSignature);
        if (parsed.unresolved()) {
            throw unresolved(call, label, internalName + " 的泛型参数含类型变量，无法静态确定");
        }
        var referenced = parsed.types();
        referenced.removeAll(REFERENCE_TYPES);
        if (referenced.isEmpty()) {
            throw unresolved(call, label, internalName + " 未声明泛型引用的具体泛型参数");
        }
        for (var name : referenced) {
            var type = load(name.replace('/', '.'), loader, call, label);
            if (!JacksonJdkTypes.isBuiltIn(type)) types.add(type);
        }
    }

    /**
     * 解析类签名中的全部类型引用，spring-core 内置的 ASM 不含 signature 包，这里按 JVMS 泛型签名语法直接扫描。
     */
    private static Signature parseSignature(String signature) {
        var types = new LinkedHashSet<String>();
        var unresolved = new boolean[1];
        var length = signature.length();
        var index = 0;
        if (index < length && signature.charAt(index) == '<') { // 跳过类型参数声明
            var depth = 0;
            while (index < length) {
                char c = signature.charAt(index++);
                if (c == '<') depth++;
                else if (c == '>' && --depth == 0) break;
            }
        }
        while (index < length) {
            char c = signature.charAt(index);
            if (c == 'L') {
                var name = readIdentifier(signature, index + 1);
                types.add(name);
                index += name.length() + 1;
                while (index < length && signature.charAt(index) == '.') { // 内部类以 . 分隔
                    var inner = readIdentifier(signature, index + 1);
                    name = name + '$' + inner;
                    types.add(name);
                    index += inner.length() + 1;
                }
            } else if (c == 'T') {
                unresolved[0] = true;
                var end = signature.indexOf(';', index);
                index = end < 0 ? length : end + 1;
            } else {
                index++;
            }
        }
        return new Signature(types, unresolved[0]);
    }

    private static String readIdentifier(String signature, int start) {
        var end = start;
        while (end < signature.length() && ";.<".indexOf(signature.charAt(end)) < 0) end++;
        return signature.substring(start, end);
    }

    /**
     * 数组取最内层元素类型，基本类型返回 null。
     */
    private static @Nullable Type elementType(Type type) {
        var current = type;
        while (current.getSort() == Type.ARRAY) current = current.getElementType();
        return current.getSort() == Type.OBJECT ? current : null;
    }

    private static Class<?> load(String name, ClassLoader loader, CallSite call, String label) {
        try {
            return Class.forName(name, false, loader);
        } catch (ClassNotFoundException | LinkageError e) {
            throw new IllegalStateException(label + " AOT 校验失败：" + call.location() + "：类型无法加载：" + name, e);
        }
    }

    private static IllegalStateException unresolved(CallSite call, String label, String message) {
        return new IllegalStateException(label + " AOT 校验失败：" + call.location() + "：" + message);
    }

    static Set<String> basePackages(ConfigurableListableBeanFactory factory) {
        var packages = new LinkedHashSet<String>();
        for (var name : factory.getBeanNamesForAnnotation(SpringBootConfiguration.class)) {
            var type = factory.getType(name);
            if (type != null) packages.add(ClassUtils.getPackageName(ClassUtils.getUserClass(type)));
        }
        if (AutoConfigurationPackages.has(factory)) packages.addAll(AutoConfigurationPackages.get(factory));
        packages.remove("");
        return packages;
    }

    static void logResolved(String label, Set<String> packages, int calls, Set<Class<?>> types) {
        log.info("[{}] packages={} calls={} types={}", label, packages, calls, types.size());
    }

    static BeanFactoryInitializationAotContribution contribution(Set<Class<?>> types) {
        return (context, _) -> {
            var hints = context.getRuntimeHints().reflection();
            for (var type : types) {
                AotUtils.REGISTRAR.registerReflectionHints(hints, type);
                log.info("register reflection hint: {}", type);
            }
        };
    }

    private record Signature(Set<String> types, boolean unresolved) {}

    private static final class ClassHeader {
        private @Nullable String signature;
        private @Nullable String superName;
    }
}
