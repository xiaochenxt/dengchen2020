package io.github.dengchen2020.core.aot;

import org.jspecify.annotations.Nullable;
import org.springframework.asm.ClassReader;
import org.springframework.asm.ClassVisitor;
import org.springframework.asm.FieldVisitor;
import org.springframework.asm.Handle;
import org.springframework.asm.Label;
import org.springframework.asm.MethodVisitor;
import org.springframework.asm.Opcodes;
import org.springframework.asm.Type;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotContribution;
import org.springframework.beans.factory.aot.BeanFactoryInitializationAotProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.util.ClassUtils;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 构建期校验：Redis Bound API 的反射/代理提示已在 native 镜像中裁剪，
 * 用户包字节码一旦引用 {@code Bound*Operations} 类型（如调用 {@code boundValueOps}）直接终止 process-aot。
 *
 * @author xiaochen
 * @since 2026/12/22
 */
public final class RedisBoundApiAotProcessor implements BeanFactoryInitializationAotProcessor {

    private static final Set<String> BOUND_TYPES = Set.of(
            "org.springframework.data.redis.core.BoundGeoOperations",
            "org.springframework.data.redis.core.BoundHashOperations",
            "org.springframework.data.redis.core.BoundKeyOperations",
            "org.springframework.data.redis.core.BoundListOperations",
            "org.springframework.data.redis.core.BoundSetOperations",
            "org.springframework.data.redis.core.BoundStreamOperations",
            "org.springframework.data.redis.core.BoundValueOperations",
            "org.springframework.data.redis.core.BoundZSetOperations");

    private static final Pattern TYPE_DESCRIPTOR = Pattern.compile("L([\\w$./]+);");

    private static final Pattern INTERNAL_NAME = Pattern.compile("[\\w$/]+");

    @Override
    public @Nullable BeanFactoryInitializationAotContribution processAheadOfTime(ConfigurableListableBeanFactory beanFactory) {
        var loader = beanFactory.getBeanClassLoader();
        if (loader == null) return null;
        var packages = BindingResolver.basePackages(beanFactory);
        if (packages.isEmpty()) return null;
        var references = scan(loader, packages);
        if (references.isEmpty()) return null;
        var details = new StringBuilder();
        for (var entry : references.entrySet()) {
            details.append("\n  - ").append(entry.getKey()).append(" ← ").append(entry.getValue());
        }
        throw new IllegalStateException("[dc-core] Redis Bound API 的反射/代理提示已从 native 镜像裁剪，"
                + "检测到用户代码引用 Bound 类型，process-aot 终止：" + details);
    }

    private static Map<String, String> scan(ClassLoader loader, Set<String> packages) {
        var references = new LinkedHashMap<String, String>();
        var resolver = new PathMatchingResourcePatternResolver(loader);
        var visited = new LinkedHashSet<String>();
        for (var basePackage : packages) {
            try {
                for (var resource : resolver.getResources("classpath*:" + ClassUtils.convertClassNameToResourcePath(basePackage)
                        + "/**/*.class")) {
                    try (var in = resource.getInputStream()) {
                        var reader = new ClassReader(in);
                        if (!visited.add(reader.getClassName())) continue;
                        var sourceClass = reader.getClassName().replace('/', '.');
                        reader.accept(new ClassVisitor(Opcodes.ASM9) {

                            @Override
                            public void visit(int version, int access, String name, String signature, String superName,
                                              String[] interfaces) {
                                add(references, sourceClass, superName);
                                add(references, sourceClass, signature);
                                if (interfaces != null) {
                                    for (var anInterface : interfaces) add(references, sourceClass, anInterface);
                                }
                            }

                            @Override
                            public void visitOuterClass(String owner, String name, String descriptor) {
                                add(references, sourceClass, owner);
                                add(references, sourceClass, descriptor);
                            }

                            @Override
                            public FieldVisitor visitField(int access, String name, String descriptor, String signature,
                                                           Object value) {
                                add(references, sourceClass, descriptor);
                                add(references, sourceClass, signature);
                                return null;
                            }

                            @Override
                            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                                                             String[] exceptions) {
                                add(references, sourceClass, descriptor);
                                add(references, sourceClass, signature);
                                if (exceptions != null) {
                                    for (var exception : exceptions) add(references, sourceClass, exception);
                                }
                                return new MethodVisitor(Opcodes.ASM9) {

                                    @Override
                                    public void visitTypeInsn(int opcode, String type) {
                                        add(references, sourceClass, type);
                                    }

                                    @Override
                                    public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                                        add(references, sourceClass, owner);
                                        add(references, sourceClass, descriptor);
                                    }

                                    @Override
                                    public void visitMethodInsn(int opcode, String owner, String name, String descriptor,
                                                               boolean isInterface) {
                                        add(references, sourceClass, owner);
                                        add(references, sourceClass, descriptor);
                                    }

                                    @Override
                                    public void visitInvokeDynamicInsn(String name, String descriptor,
                                                                       Handle bootstrapMethodHandle,
                                                                       Object... bootstrapMethodArguments) {
                                        add(references, sourceClass, descriptor);
                                        for (var argument : bootstrapMethodArguments) {
                                            if (argument instanceof Type type) {
                                                add(references, sourceClass, type.getInternalName());
                                            } else if (argument instanceof Handle handle) {
                                                add(references, sourceClass, handle.getOwner());
                                                add(references, sourceClass, handle.getDesc());
                                            }
                                        }
                                    }

                                    @Override
                                    public void visitLdcInsn(Object value) {
                                        if (value instanceof Type type) add(references, sourceClass, type.getInternalName());
                                    }

                                    @Override
                                    public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
                                        add(references, sourceClass, descriptor);
                                    }

                                    @Override
                                    public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
                                        add(references, sourceClass, type);
                                    }

                                };
                            }

                        }, ClassReader.SKIP_FRAMES);
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException("[dc-core] 扫描用户包类型引用失败：" + basePackage, e);
            }
        }
        return references;
    }

    private static void add(Map<String, String> references, String sourceClass, @Nullable String raw) {
        if (raw == null || raw.isEmpty()) return;
        var matcher = TYPE_DESCRIPTOR.matcher(raw);
        var matched = false;
        while (matcher.find()) {
            matched = true;
            var type = matcher.group(1).replace('/', '.');
            if (BOUND_TYPES.contains(type)) references.putIfAbsent(type, sourceClass);
        }
        if (!matched && INTERNAL_NAME.matcher(raw).matches()) {
            var type = raw.replace('/', '.');
            if (BOUND_TYPES.contains(type)) references.putIfAbsent(type, sourceClass);
        }
    }
}
