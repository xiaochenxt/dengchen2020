package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.utils.bean.BeanUtils;
import io.github.dengchen2020.core.utils.bean.aot.BeanOperation.Kind;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.asm.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.util.ClassUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 仅在基本块内跟踪真实操作数来源，不猜测最近的 lambda，也不跨方法推断动态 Supplier。
 * ASM 只读取调用点；操作实现由源码生成器生成 Java 文件。
 */
@NullMarked
final class BeanUtilsCallScanner {

    private static final String OWNER = Type.getInternalName(BeanUtils.class);
    private static final String SUPPLIER = "Ljava/util/function/Supplier;";
    private static final String CLASS = "Ljava/lang/Class;";

    record CallSite(String location, Kind kind, @Nullable String source, @Nullable String target) {}

    private BeanUtilsCallScanner() {}

    static List<CallSite> scan(ClassLoader loader, Set<String> packages) {
        var resolver = new PathMatchingResourcePatternResolver(loader);
        var calls = new ArrayList<CallSite>();
        var visited = new HashSet<String>();
        for (var basePackage : packages) {
            try {
                for (var resource : resolver.getResources("classpath*:" + ClassUtils.convertClassNameToResourcePath(basePackage)
                        + "/**/*.class")) {
                    try (var in = resource.getInputStream()) {
                        var reader = new ClassReader(in);
                        if (visited.add(reader.getClassName()) && !reader.getClassName().equals(OWNER)) {
                            scanClass(reader, calls);
                        }
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException("扫描 BeanUtils 调用失败：" + basePackage, e);
            }
        }
        return calls;
    }

    static void scanClass(ClassReader reader, List<CallSite> calls) {
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, @Nullable String signature,
                                             String @Nullable [] exceptions) {
                return new CallVisitor(reader.getClassName().replace('/', '.') + "#" + name + descriptor, calls);
            }
        }, ClassReader.SKIP_FRAMES);
    }

    private record Value(@Nullable String supplier, @Nullable String literal) {
        private static final Value UNKNOWN = new Value(null, null);
    }

    private static final class CallVisitor extends MethodVisitor {
        private final String location;
        private final List<CallSite> calls;
        private final List<Runnable> instructions = new ArrayList<>();
        private final Set<Label> boundaries = new HashSet<>();
        // 按 JVM 槽位跟踪，long/double 占两个未知槽，DUP 系列按槽位重排。
        private final List<Value> stack = new ArrayList<>();
        private int line;

        CallVisitor(String location, List<CallSite> calls) {
            super(Opcodes.ASM9);
            this.location = location;
            this.calls = calls;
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
                if (value instanceof Type type && type.getSort() == Type.OBJECT) {
                    stack.add(new Value(null, type.getClassName()));
                } else if (value instanceof ConstantDynamic dynamic) {
                    push(Type.getType(dynamic.getDescriptor()).getSize());
                } else push(value instanceof Long || value instanceof Double ? 2 : 1);
            });
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            instructions.add(() -> {
                switch (opcode) {
                    case Opcodes.NEW -> push(1);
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
                    case Opcodes.GETSTATIC -> push(size);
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
                        && arguments.length >= 3 && arguments[2] instanceof Type instantiated
                        && instantiated.getReturnType().getSort() == Type.OBJECT) {
                    stack.add(new Value(instantiated.getReturnType().getClassName(), null));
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
                if (opcode == Opcodes.INVOKESTATIC && OWNER.equals(owner) && types.length > 0
                        && SUPPLIER.equals(types[0].getDescriptor())) {
                    Kind kind = switch (name) {
                        case "copyProperties" -> Kind.COPY;
                        case "convertValue" -> Kind.RECORD;
                        case "getNullPropertyNames", "getNullPropertyNameSet" -> Kind.NULL_PROPERTIES;
                        default -> null;
                    };
                    if (kind == Kind.NULL_PROPERTIES) {
                        calls.add(new CallSite(location + ":" + line, kind, values[0].supplier, Object.class.getName()));
                    } else if (kind != null && types.length >= 2) {
                        String target = kind == Kind.COPY && SUPPLIER.equals(types[1].getDescriptor()) ? values[1].supplier
                                : kind == Kind.RECORD && CLASS.equals(types[1].getDescriptor()) ? values[1].literal : null;
                        calls.add(new CallSite(location + ":" + line, kind, values[0].supplier, target));
                    }
                }
                push(Type.getReturnType(descriptor).getSize());
            });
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
