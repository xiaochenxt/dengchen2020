package io.github.dengchen2020.aot.exclude.support;

import org.springframework.asm.AnnotationVisitor;
import org.springframework.asm.ClassReader;
import org.springframework.asm.ClassVisitor;
import org.springframework.asm.FieldVisitor;
import org.springframework.asm.Handle;
import org.springframework.asm.Label;
import org.springframework.asm.MethodVisitor;
import org.springframework.asm.Opcodes;
import org.springframework.asm.RecordComponentVisitor;
import org.springframework.asm.Type;
import org.springframework.asm.TypePath;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.util.ClassUtils;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 扫描指定包下 class 文件中出现的所有类型引用（继承关系、字段、方法签名、泛型签名、注解、指令操作数）
 * 与注解使用，用于在构建期判断用户代码是否引用了某个类型或使用了某个注解。
 *
 * @author xiaochen
 * @since 2026/12/10
 */
final class TypeReferenceScanner {

    /**
     * @param types       出现过的类型引用全限定名
     * @param annotations 作为注解使用过的注解类型全限定名
     * @param superTypes  用户包内类全限定名 → 直接父类与接口全限定名
     */
    record ScanResult(Set<String> types, Set<String> annotations, Map<String, Set<String>> superTypes) {}

    /** 描述符或泛型签名中的类型引用，如 {@code Lfoo/Bar;}。 */
    private static final Pattern TYPE_DESCRIPTOR = Pattern.compile("L([\\w$./]+);");

    /** 纯内部名，如 {@code foo/Bar$Baz}。 */
    private static final Pattern INTERNAL_NAME = Pattern.compile("[\\w$/]+");

    private TypeReferenceScanner() {}

    static ScanResult scan(ClassLoader loader, Set<String> packages) {
        var resolver = new PathMatchingResourcePatternResolver(loader);
        var types = new HashSet<String>();
        var annotations = new HashSet<String>();
        var superTypes = new HashMap<String, Set<String>>();
        var visited = new HashSet<String>();
        for (var basePackage : packages) {
            try {
                for (var resource : resolver.getResources("classpath*:" + ClassUtils.convertClassNameToResourcePath(basePackage)
                        + "/**/*.class")) {
                    try (var in = resource.getInputStream()) {
                        var reader = new ClassReader(in);
                        if (visited.add(reader.getClassName())) scanClass(reader, types, annotations, superTypes);
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException("扫描用户包类型引用失败：" + basePackage, e);
            }
        }
        return new ScanResult(types, annotations, superTypes);
    }

    /**
     * 判断用户包中是否存在直接或间接继承/实现给定类型的类，父类型链超出用户包时按 classpath 字节码补全。
     */
    static boolean isAnySubtypeOf(ClassLoader loader, ScanResult result, String targetType) {
        var superTypes = new HashMap<>(result.superTypes());
        for (var className : result.superTypes().keySet()) {
            var visited = new HashSet<String>();
            var stack = new ArrayDeque<String>();
            stack.push(className);
            while (!stack.isEmpty()) {
                var current = stack.pop();
                if (!visited.add(current)) continue;
                if (current.equals(targetType)) return true;
                for (var superType : superTypes.computeIfAbsent(current, name -> readDirectSuperTypes(loader, name))) {
                    if (superType.equals(targetType)) return true;
                    if (!visited.contains(superType)) stack.push(superType);
                }
            }
        }
        return false;
    }

    private static Set<String> readDirectSuperTypes(ClassLoader loader, String className) {
        try (var in = loader.getResourceAsStream(className.replace('.', '/') + ".class")) {
            if (in == null) return Set.of();
            var reader = new ClassReader(in);
            var supers = new HashSet<String>();
            if (reader.getSuperName() != null) supers.add(reader.getSuperName().replace('/', '.'));
            for (var anInterface : reader.getInterfaces()) supers.add(anInterface.replace('/', '.'));
            return supers;
        } catch (IOException e) {
            return Set.of();
        }
    }

    private static void scanClass(ClassReader reader, Set<String> types, Set<String> annotations,
                                  Map<String, Set<String>> superTypes) {
        reader.accept(new ClassVisitor(Opcodes.ASM9) {

            @Override
            public void visit(int version, int access, String name, String signature, String superName, String[] interfaces) {
                add(types, superName);
                add(types, signature);
                var supers = new HashSet<String>();
                if (superName != null) supers.add(superName.replace('/', '.'));
                if (interfaces != null) {
                    for (var anInterface : interfaces) {
                        add(types, anInterface);
                        supers.add(anInterface.replace('/', '.'));
                    }
                }
                superTypes.put(name.replace('/', '.'), supers);
            }

            @Override
            public void visitOuterClass(String owner, String name, String descriptor) {
                add(types, owner);
                add(types, descriptor);
            }

            @Override
            public void visitInnerClass(String name, String outerName, String innerName, int access) {
                add(types, name);
                add(types, outerName);
            }

            @Override
            public void visitNestHost(String nestHost) {
                add(types, nestHost);
            }

            @Override
            public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                return annotated(types, annotations, descriptor);
            }

            @Override
            public AnnotationVisitor visitTypeAnnotation(int typeRef, TypePath typePath, String descriptor, boolean visible) {
                return annotated(types, annotations, descriptor);
            }

            @Override
            public RecordComponentVisitor visitRecordComponent(String name, String descriptor, String signature) {
                add(types, descriptor);
                add(types, signature);
                return recordComponentVisitor(types, annotations);
            }

            @Override
            public FieldVisitor visitField(int access, String name, String descriptor, String signature, Object value) {
                add(types, descriptor);
                add(types, signature);
                return fieldVisitor(types, annotations);
            }

            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                                             String[] exceptions) {
                add(types, descriptor);
                add(types, signature);
                if (exceptions != null) {
                    for (var exception : exceptions) add(types, exception);
                }
                return methodVisitor(types, annotations);
            }

        }, ClassReader.SKIP_FRAMES);
    }

    /**
     * 字段与 record 组件都只需转发注解访问，实现完全相同；ASM 的 FieldVisitor 与 RecordComponentVisitor
     * 没有公共父类，无法合并实现，只能各写一遍。
     */
    @SuppressWarnings("DuplicatedCode")
    private static RecordComponentVisitor recordComponentVisitor(Set<String> types, Set<String> annotations) {
        return new RecordComponentVisitor(Opcodes.ASM9) {

            @Override
            public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                return annotated(types, annotations, descriptor);
            }

            @Override
            public AnnotationVisitor visitTypeAnnotation(int typeRef, TypePath typePath, String descriptor, boolean visible) {
                return annotated(types, annotations, descriptor);
            }

        };
    }

    @SuppressWarnings("DuplicatedCode")
    private static FieldVisitor fieldVisitor(Set<String> types, Set<String> annotations) {
        return new FieldVisitor(Opcodes.ASM9) {

            @Override
            public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                return annotated(types, annotations, descriptor);
            }

            @Override
            public AnnotationVisitor visitTypeAnnotation(int typeRef, TypePath typePath, String descriptor, boolean visible) {
                return annotated(types, annotations, descriptor);
            }

        };
    }

    private static MethodVisitor methodVisitor(Set<String> types, Set<String> annotations) {
        return new MethodVisitor(Opcodes.ASM9) {

            @Override
            public AnnotationVisitor visitAnnotationDefault() {
                return annotationVisitor(types, annotations);
            }

            @Override
            public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                return annotated(types, annotations, descriptor);
            }

            @Override
            public AnnotationVisitor visitTypeAnnotation(int typeRef, TypePath typePath, String descriptor, boolean visible) {
                return annotated(types, annotations, descriptor);
            }

            @Override
            public AnnotationVisitor visitParameterAnnotation(int parameter, String descriptor, boolean visible) {
                return annotated(types, annotations, descriptor);
            }

            @Override
            public void visitTypeInsn(int opcode, String type) {
                add(types, type);
            }

            @Override
            public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
                add(types, owner);
                add(types, descriptor);
            }

            @Override
            public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
                add(types, owner);
                add(types, descriptor);
            }

            @Override
            public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrapMethodHandle,
                                               Object... bootstrapMethodArguments) {
                add(types, descriptor);
                for (var argument : bootstrapMethodArguments) {
                    if (argument instanceof Type type) add(types, type.getInternalName());
                    else if (argument instanceof Handle handle) {
                        add(types, handle.getOwner());
                        add(types, handle.getDesc());
                    }
                }
            }

            @Override
            public void visitLdcInsn(Object value) {
                if (value instanceof Type type) add(types, type.getInternalName());
            }

            @Override
            public void visitMultiANewArrayInsn(String descriptor, int numDimensions) {
                add(types, descriptor);
            }

            @Override
            public void visitTryCatchBlock(Label start, Label end, Label handler, String type) {
                add(types, type);
            }

        };
    }

    private static AnnotationVisitor annotated(Set<String> types, Set<String> annotations, String descriptor) {
        addAnnotation(types, annotations, descriptor);
        return annotationVisitor(types, annotations);
    }

    private static AnnotationVisitor annotationVisitor(Set<String> types, Set<String> annotations) {
        return new AnnotationVisitor(Opcodes.ASM9) {

            @Override
            public void visit(String name, Object value) {
                if (value instanceof Type type) add(types, type.getInternalName());
            }

            @Override
            public void visitEnum(String name, String descriptor, String value) {
                add(types, descriptor);
            }

            @Override
            public AnnotationVisitor visitAnnotation(String name, String descriptor) {
                // 注解属性里的嵌套注解同样算使用
                addAnnotation(types, annotations, descriptor);
                return this;
            }

            @Override
            public AnnotationVisitor visitArray(String name) {
                return this;
            }

        };
    }

    private static void addAnnotation(Set<String> types, Set<String> annotations, String descriptor) {
        add(types, descriptor);
        var matcher = TYPE_DESCRIPTOR.matcher(descriptor);
        if (matcher.find()) annotations.add(matcher.group(1).replace('/', '.'));
    }

    private static void add(Set<String> types, String raw) {
        if (raw == null || raw.isEmpty()) return;
        var matcher = TYPE_DESCRIPTOR.matcher(raw);
        var matched = false;
        while (matcher.find()) {
            types.add(matcher.group(1).replace('/', '.'));
            matched = true;
        }
        if (!matched && INTERNAL_NAME.matcher(raw).matches()) types.add(raw.replace('/', '.'));
    }

}
