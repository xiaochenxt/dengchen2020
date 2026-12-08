package io.github.dengchen2020.core.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.asm.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.util.ClassUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 扫描序列化工具类的调用点，仅在基本块内跟踪真实操作数来源：
 * 就地 lambda 的 {@code Supplier}、{@code Class} 字面量、就地 new 的 {@code TypeReference} 匿名类。
 * 需要但无法静态确定的类型记录为 {@link #UNRESOLVED}，由处理器在构建期报错。
 */
@NullMarked
final class BindingCallScanner {

    private static final String SUPPLIER = "Ljava/util/function/Supplier;";
    private static final String CLASS = "Ljava/lang/Class;";
    private static final String TYPE_REFERENCE = "Ltools/jackson/core/type/TypeReference;";

    /** {@code int.class} 等基本类型类字面量编译为包装类的 {@code TYPE} 字段访问。 */
    private static final Map<String, String> PRIMITIVE_TYPE_FIELDS = Map.of(
            "java/lang/Boolean", "Z",
            "java/lang/Byte", "B",
            "java/lang/Character", "C",
            "java/lang/Short", "S",
            "java/lang/Integer", "I",
            "java/lang/Long", "J",
            "java/lang/Float", "F",
            "java/lang/Double", "D",
            "java/lang/Void", "V");

    static final String UNRESOLVED = "?";

    /**
     * @param source       {@code Supplier} 的返回类型描述符，无需解析时为 null
     * @param classTarget  {@code Class} 字面量描述符，无需解析时为 null
     * @param reference    {@code TypeReference} 匿名类内部名，无需解析时为 null
     */
    record CallSite(String location, @Nullable String source, @Nullable String classTarget, @Nullable String reference) {}

    private BindingCallScanner() {}

    static List<CallSite> scan(ClassLoader loader, Set<String> packages, Set<String> owners, Set<String> signatures) {
        var resolver = new PathMatchingResourcePatternResolver(loader);
        var calls = new ArrayList<CallSite>();
        var visited = new HashSet<String>();
        for (var basePackage : packages) {
            try {
                for (var resource : resolver.getResources("classpath*:" + ClassUtils.convertClassNameToResourcePath(basePackage)
                        + "/**/*.class")) {
                    try (var in = resource.getInputStream()) {
                        var reader = new ClassReader(in);
                        var name = reader.getClassName();
                        if (visited.add(name) && !owners.contains(name)) {
                            scanClass(reader, calls, owners, signatures);
                        }
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException("扫描序列化工具类调用失败：" + basePackage, e);
            }
        }
        return calls;
    }

    static void scanClass(ClassReader reader, List<CallSite> calls, Set<String> owners, Set<String> signatures) {
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, @Nullable String signature,
                                             String @Nullable [] exceptions) {
                return new CallVisitor(reader.getClassName().replace('/', '.') + "#" + name + descriptor, calls,
                        owners, signatures);
            }
        }, ClassReader.SKIP_FRAMES);
    }

    /**
     * 方法签名白名单格式：{@code 方法名(参数描述符)}，与字节码中的参数部分一致。
     */
    static String signature(String name, String descriptor) {
        return name + descriptor.substring(0, descriptor.indexOf(')') + 1);
    }

    private record Value(@Nullable String supplier, @Nullable String literal, @Nullable String newType) {
        private static final Value UNKNOWN = new Value(null, null, null);
    }

    private static String orUnresolved(@Nullable String value) {
        return value == null ? UNRESOLVED : value;
    }

    private static final class CallVisitor extends MethodVisitor {
        private final String location;
        private final List<CallSite> calls;
        private final Set<String> owners;
        private final Set<String> signatures;
        private final List<Runnable> instructions = new ArrayList<>();
        private final Set<Label> boundaries = new HashSet<>();
        // 按 JVM 槽位跟踪，long/double 占两个未知槽，DUP 系列按槽位重排。
        private final List<Value> stack = new ArrayList<>();
        private int line;

        CallVisitor(String location, List<CallSite> calls, Set<String> owners, Set<String> signatures) {
            super(Opcodes.ASM9);
            this.location = location;
            this.calls = calls;
            this.owners = owners;
            this.signatures = signatures;
        }

        private Value pop() {
            return stack.isEmpty() ? Value.UNKNOWN : stack.removeLast();
        }

        private void pop(int slots) {
            for (int i = 0; i < slots; i++) pop();
        }

        private void push(int slots) {
            for (int i = 0; i < slots; i++) stack.add(Value.UNKNOWN);
        }

        private void effect(int consumed, int produced) {
            pop(consumed);
            push(produced);
        }

        private void duplicate(int slots, int beneath) {
            var top = new ArrayList<Value>();
            var bottom = new ArrayList<Value>();
            for (int i = 0; i < slots; i++) top.addFirst(pop());
            for (int i = 0; i < beneath; i++) bottom.addFirst(pop());
            stack.addAll(top);
            stack.addAll(bottom);
            stack.addAll(top);
        }

        @Override
        public void visitLineNumber(int line, Label start) {
            instructions.add(() -> this.line = line);
        }

        @Override
        public void visitLabel(Label label) {
            instructions.add(() -> { if (boundaries.contains(label)) stack.clear(); });
        }

        @Override
        public void visitTryCatchBlock(Label start, Label end, Label handler, @Nullable String type) {
            boundaries.add(start);
            boundaries.add(end);
            boundaries.add(handler);
        }

        @Override
        public void visitJumpInsn(int opcode, Label label) {
            boundaries.add(label);
            instructions.add(stack::clear);
        }

        @Override
        public void visitTableSwitchInsn(int min, int max, Label dflt, Label... labels) {
            boundaries.add(dflt);
            boundaries.addAll(List.of(labels));
            instructions.add(stack::clear);
        }

        @Override
        public void visitLookupSwitchInsn(Label dflt, int[] keys, Label[] labels) {
            boundaries.add(dflt);
            boundaries.addAll(List.of(labels));
            instructions.add(stack::clear);
        }

        @Override
        public void visitVarInsn(int opcode, int varIndex) {
            instructions.add(() -> {
                switch (opcode) {
                    case Opcodes.ILOAD, Opcodes.FLOAD, Opcodes.ALOAD -> push(1);
                    case Opcodes.LLOAD, Opcodes.DLOAD -> push(2);
                    case Opcodes.ISTORE, Opcodes.FSTORE, Opcodes.ASTORE -> pop(1);
                    case Opcodes.LSTORE, Opcodes.DSTORE -> pop(2);
                    default -> stack.clear();
                }
            });
        }

        @Override
        public void visitIntInsn(int opcode, int operand) {
            instructions.add(() -> { if (opcode == Opcodes.NEWARRAY) effect(1, 1); else push(1); });
        }

        @Override
        public void visitLdcInsn(Object value) {
            instructions.add(() -> {
                // Class 常量（含 int.class 等基本类型）的 sort 均非 METHOD，方法类型常量不是 Class 字面量。
                if (value instanceof Type type && type.getSort() != Type.METHOD) {
                    stack.add(new Value(null, type.getDescriptor(), null));
                } else if (value instanceof ConstantDynamic dynamic) {
                    push(Type.getType(dynamic.getDescriptor()).getSize());
                } else push(value instanceof Long || value instanceof Double ? 2 : 1);
            });
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            instructions.add(() -> {
                switch (opcode) {
                    case Opcodes.NEW -> stack.add(new Value(null, null, type));
                    case Opcodes.ANEWARRAY, Opcodes.INSTANCEOF -> effect(1, 1);
                    case Opcodes.CHECKCAST -> { /* 类型转换不改变参数来源。 */ }
                    default -> stack.clear();
                }
            });
        }

        @Override
        public void visitMultiANewArrayInsn(String descriptor, int dimensions) {
            instructions.add(() -> effect(dimensions, 1));
        }

        @Override
        public void visitFieldInsn(int opcode, String owner, String name, String descriptor) {
            instructions.add(() -> {
                int size = Type.getType(descriptor).getSize();
                switch (opcode) {
                    case Opcodes.GETSTATIC -> {
                        var primitive = "TYPE".equals(name) ? PRIMITIVE_TYPE_FIELDS.get(owner) : null;
                        if (primitive == null) push(size);
                        else stack.add(new Value(null, primitive, null));
                    }
                    case Opcodes.PUTSTATIC -> pop(size);
                    case Opcodes.GETFIELD -> effect(1, size);
                    case Opcodes.PUTFIELD -> pop(size + 1);
                    default -> stack.clear();
                }
            });
        }

        @Override
        public void visitInvokeDynamicInsn(String name, String descriptor, Handle bootstrap, Object... arguments) {
            instructions.add(() -> {
                for (var argument : Type.getArgumentTypes(descriptor)) pop(argument.getSize());
                var result = Type.getReturnType(descriptor);
                if (SUPPLIER.equals(result.getDescriptor()) && "java/lang/invoke/LambdaMetafactory".equals(bootstrap.getOwner())
                        && ("metafactory".equals(bootstrap.getName()) || "altMetafactory".equals(bootstrap.getName()))
                        && arguments.length >= 3 && arguments[2] instanceof Type instantiated) {
                    stack.add(new Value(instantiated.getReturnType().getDescriptor(), null, null));
                } else push(result.getSize());
            });
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
            instructions.add(() -> {
                var types = Type.getArgumentTypes(descriptor);
                var values = new Value[types.length];
                for (int i = types.length - 1; i >= 0; i--) {
                    values[i] = pop();
                    pop(types[i].getSize() - 1);
                }
                if (opcode != Opcodes.INVOKESTATIC) pop();
                if (owners.contains(owner) && opcode != Opcodes.INVOKESPECIAL
                        && signatures.contains(signature(name, descriptor))) {
                    collect(types, values);
                }
                push(Type.getReturnType(descriptor).getSize());
            });
        }

        private void collect(Type[] types, Value[] values) {
            String source = null;
            String classTarget = null;
            String reference = null;
            for (int i = 0; i < types.length; i++) {
                var descriptor = types[i].getDescriptor();
                if (SUPPLIER.equals(descriptor) && source == null) source = orUnresolved(values[i].supplier());
                else if (CLASS.equals(descriptor) && classTarget == null) classTarget = orUnresolved(values[i].literal());
                else if (TYPE_REFERENCE.equals(descriptor) && reference == null) reference = orUnresolved(values[i].newType());
            }
            if (source == null && classTarget == null && reference == null) return;
            calls.add(new CallSite(location + ":" + line, source, classTarget, reference));
        }

        @Override
        public void visitInsn(int opcode) {
            instructions.add(() -> {
                switch (opcode) {
                    case Opcodes.NOP -> { }
                    case Opcodes.ACONST_NULL, Opcodes.ICONST_M1, Opcodes.ICONST_0, Opcodes.ICONST_1,
                         Opcodes.ICONST_2, Opcodes.ICONST_3, Opcodes.ICONST_4, Opcodes.ICONST_5,
                         Opcodes.FCONST_0, Opcodes.FCONST_1, Opcodes.FCONST_2 -> push(1);
                    case Opcodes.LCONST_0, Opcodes.LCONST_1, Opcodes.DCONST_0, Opcodes.DCONST_1 -> push(2);
                    case Opcodes.POP, Opcodes.MONITORENTER, Opcodes.MONITOREXIT -> pop(1);
                    case Opcodes.POP2 -> pop(2);
                    case Opcodes.DUP -> duplicate(1, 0);
                    case Opcodes.DUP_X1 -> duplicate(1, 1);
                    case Opcodes.DUP_X2 -> duplicate(1, 2);
                    case Opcodes.DUP2 -> duplicate(2, 0);
                    case Opcodes.DUP2_X1 -> duplicate(2, 1);
                    case Opcodes.DUP2_X2 -> duplicate(2, 2);
                    case Opcodes.SWAP -> {
                        var first = pop();
                        var second = pop();
                        stack.add(first);
                        stack.add(second);
                    }
                    case Opcodes.IALOAD, Opcodes.FALOAD, Opcodes.AALOAD, Opcodes.BALOAD, Opcodes.CALOAD,
                         Opcodes.SALOAD, Opcodes.IADD, Opcodes.ISUB, Opcodes.IMUL, Opcodes.IDIV, Opcodes.IREM,
                         Opcodes.FADD, Opcodes.FSUB, Opcodes.FMUL, Opcodes.FDIV, Opcodes.FREM,
                         Opcodes.ISHL, Opcodes.ISHR, Opcodes.IUSHR, Opcodes.IAND, Opcodes.IOR, Opcodes.IXOR,
                         Opcodes.L2I, Opcodes.L2F, Opcodes.D2I, Opcodes.D2F, Opcodes.FCMPL, Opcodes.FCMPG -> effect(2, 1);
                    case Opcodes.LALOAD, Opcodes.DALOAD, Opcodes.LNEG, Opcodes.DNEG, Opcodes.L2D, Opcodes.D2L -> effect(2, 2);
                    case Opcodes.IASTORE, Opcodes.FASTORE, Opcodes.AASTORE, Opcodes.BASTORE,
                         Opcodes.CASTORE, Opcodes.SASTORE -> pop(3);
                    case Opcodes.LASTORE, Opcodes.DASTORE -> pop(4);
                    case Opcodes.LADD, Opcodes.LSUB, Opcodes.LMUL, Opcodes.LDIV, Opcodes.LREM,
                         Opcodes.DADD, Opcodes.DSUB, Opcodes.DMUL, Opcodes.DDIV, Opcodes.DREM,
                         Opcodes.LAND, Opcodes.LOR, Opcodes.LXOR -> effect(4, 2);
                    case Opcodes.LSHL, Opcodes.LSHR, Opcodes.LUSHR -> effect(3, 2);
                    case Opcodes.INEG, Opcodes.FNEG, Opcodes.I2F, Opcodes.F2I, Opcodes.I2B,
                         Opcodes.I2C, Opcodes.I2S, Opcodes.ARRAYLENGTH -> effect(1, 1);
                    case Opcodes.I2L, Opcodes.I2D, Opcodes.F2L, Opcodes.F2D -> effect(1, 2);
                    case Opcodes.LCMP, Opcodes.DCMPL, Opcodes.DCMPG -> effect(4, 1);
                    default -> stack.clear(); // 返回、抛出异常或不支持的指令结束当前可分析块。
                }
            });
        }

        @Override
        public void visitEnd() {
            instructions.forEach(Runnable::run);
        }
    }
}
