package io.github.dengchen2020.core.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.asm.*;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.util.ClassUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 扫描序列化相关调用点，按「owner → 方法规则」精确匹配，规则中的参数角色决定取哪个操作数的静态类型：
 * 就地 lambda 的 {@code Supplier} 返回类型、{@code Class} 字面量、泛型引用匿名类、对象的静态声明类型。
 * 仅在基本块内跟踪操作数来源，跨分支的局部变量按未知处理；需要但无法静态确定的类型记录为 {@link #UNRESOLVED}，
 * 由处理器在构建期报错。
 */
@NullMarked
public final class BindingCallScanner {

    /** 参数角色。 */
    public enum Role {
        /** 就地 lambda 的 {@code Supplier}，取其返回类型。 */
        SUPPLIER_SOURCE,
        /** 普通对象参数，取其静态声明类型。 */
        OBJECT_SOURCE,
        /** {@code Class} 字面量。 */
        CLASS_TARGET,
        /** 泛型引用匿名类（{@code TypeReference}、{@code ParameterizedTypeReference}）。 */
        REFERENCE
    }

    /**
     * @param signature {@code 方法名(参数描述符)}，与字节码中的参数部分一致
     * @param roles     参数下标 → 角色
     */
    public record Rule(String signature, Map<Integer, Role> roles) {}

    /**
     * @param source      序列化源类型描述符，无需解析时为 null
     * @param classTarget 反序列化目标 {@code Class} 字面量描述符，无需解析时为 null
     * @param reference   泛型引用匿名类内部名，无需解析时为 null
     */
    public record CallSite(String location, @Nullable String source, @Nullable String classTarget, @Nullable String reference) {}

    private static final String SUPPLIER = "Ljava/util/function/Supplier;";

    /** 泛型引用匿名类允许的父类。 */
    static final Set<String> REFERENCE_TYPES = Set.of(
            "tools/jackson/core/type/TypeReference",
            "org/springframework/core/ParameterizedTypeReference");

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

    private BindingCallScanner() {}

    public static List<CallSite> scan(ClassLoader loader, Set<String> packages, Map<String, List<Rule>> rules) {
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
                        if (visited.add(name) && !rules.containsKey(name)) {
                            scanClass(reader, calls, rules);
                        }
                    }
                }
            } catch (IOException e) {
                throw new IllegalStateException("扫描序列化相关调用失败：" + basePackage, e);
            }
        }
        return calls;
    }

    public static void scanClass(ClassReader reader, List<CallSite> calls, Map<String, List<Rule>> rules) {
        var owner = reader.getClassName();
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, @Nullable String signature,
                                             String @Nullable [] exceptions) {
                return new CallVisitor(owner.replace('/', '.') + "#" + name + descriptor, calls, rules,
                        owner, access, descriptor);
            }
        }, ClassReader.SKIP_FRAMES);
    }

    /**
     * 方法签名白名单格式：{@code 方法名(参数描述符)}，与字节码中的参数部分一致。
     */
    static String signature(String name, String descriptor) {
        return name + descriptor.substring(0, descriptor.indexOf(')') + 1);
    }

    /**
     * @param supplier   lambda 合成方法的返回类型描述符
     * @param literal    {@code Class} 字面量描述符
     * @param descriptor 对象的静态类型描述符
     */
    private record Value(@Nullable String supplier, @Nullable String literal, @Nullable String descriptor) {
        private static final Value UNKNOWN = new Value(null, null, null);

        private static Value ofType(String descriptor) {
            return new Value(null, null, descriptor);
        }

        private Value withType(String internalName) {
            return new Value(supplier, literal, "L" + internalName + ";");
        }
    }

    private static String orUnresolved(@Nullable String value) {
        return value == null ? UNRESOLVED : value;
    }

    private static final class CallVisitor extends MethodVisitor {
        private final String location;
        private final List<CallSite> calls;
        private final Map<String, List<Rule>> rules;
        private final Map<Integer, Value> locals = new HashMap<>();
        private final Set<Integer> assigned = new HashSet<>();
        private final List<Runnable> instructions = new ArrayList<>();
        private final Set<Label> branchTargets = new HashSet<>();
        private final Map<Label, List<Value>> pendingStacks = new HashMap<>();
        private final Set<Label> tryBoundaries = new HashSet<>();
        // 按 JVM 槽位跟踪，long/double 占两个未知槽，DUP 系列按槽位重排。
        private final List<Value> stack = new ArrayList<>();
        private int line;

        CallVisitor(String location, List<CallSite> calls, Map<String, List<Rule>> rules,
                    String owner, int access, String descriptor) {
            super(Opcodes.ASM9);
            this.location = location;
            this.calls = calls;
            this.rules = rules;
            this.locals.putAll(initializeParameters(owner, access, descriptor));
        }

        private static Map<Integer, Value> initializeParameters(String owner, int access, String descriptor) {
            var values = new HashMap<Integer, Value>();
            var slot = 0;
            if ((access & Opcodes.ACC_STATIC) == 0) {
                values.put(slot++, Value.ofType("L" + owner + ";"));
            }
            for (var argument : Type.getArgumentTypes(descriptor)) {
                if (argument.getSort() == Type.OBJECT || argument.getSort() == Type.ARRAY) {
                    values.put(slot, Value.ofType(argument.getDescriptor()));
                }
                slot += argument.getSize();
            }
            return values;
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

        /**
         * 按值类型压栈：对象/数组带静态类型，其余按槽位宽度压未知值。
         */
        private void pushTyped(String descriptor) {
            var type = Type.getType(descriptor);
            if (type.getSort() == Type.OBJECT || type.getSort() == Type.ARRAY) {
                stack.add(Value.ofType(descriptor));
            } else {
                push(type.getSize());
            }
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

        /**
         * 条件跳转：消耗条件值后记录跳转目标的入口栈，fall-through 保留当前栈（三元表达式实参依赖分支前的栈值）；
         * 已发生的赋值视为已提交。
         */
        private void conditionalJump(Label label, int conditionSlots) {
            pop(conditionSlots);
            pendingStacks.put(label, List.copyOf(stack));
            assigned.clear();
        }

        /**
         * 分支汇合后失效分支内赋值的局部变量，避免把某条路径的赋值当成所有路径的结果。
         */
        private void invalidateAssigned() {
            for (var slot : assigned) locals.put(slot, Value.UNKNOWN);
            assigned.clear();
        }

        @Override
        public void visitLineNumber(int line, Label start) {
            instructions.add(() -> this.line = line);
        }

        @Override
        public void visitLabel(Label label) {
            instructions.add(() -> {
                var snapshot = pendingStacks.get(label);
                if (snapshot != null) {
                    stack.clear();
                    stack.addAll(snapshot);
                    invalidateAssigned();
                } else if (branchTargets.contains(label)) {
                    // 向后跳转（如循环）的入口栈不可知，按原语义清栈并失效分支内赋值。
                    stack.clear();
                    invalidateAssigned();
                } else if (tryBoundaries.contains(label)) {
                    stack.clear();
                }
            });
        }

        @Override
        public void visitTryCatchBlock(Label start, Label end, Label handler, @Nullable String type) {
            // try 边界只清栈，异常路径下未完成的赋值按最后一次赋值近似。
            tryBoundaries.add(start);
            tryBoundaries.add(end);
            tryBoundaries.add(handler);
        }

        @Override
        public void visitJumpInsn(int opcode, Label label) {
            branchTargets.add(label);
            instructions.add(() -> {
                if (opcode == Opcodes.GOTO || opcode == Opcodes.JSR) {
                    pendingStacks.put(label, List.copyOf(stack));
                    stack.clear();
                } else {
                    conditionalJump(label, conditionSlots(opcode));
                }
            });
        }

        private static int conditionSlots(int opcode) {
            return switch (opcode) {
                case Opcodes.IF_ICMPEQ, Opcodes.IF_ICMPNE, Opcodes.IF_ICMPLT, Opcodes.IF_ICMPGE, Opcodes.IF_ICMPGT,
                     Opcodes.IF_ICMPLE, Opcodes.IF_ACMPEQ, Opcodes.IF_ACMPNE -> 2;
                default -> 1;
            };
        }

        @Override
        public void visitTableSwitchInsn(int min, int max, Label dflt, Label... labels) {
            branchTargets.add(dflt);
            branchTargets.addAll(List.of(labels));
            instructions.add(() -> switchJump(dflt, labels));
        }

        @Override
        public void visitLookupSwitchInsn(Label dflt, int[] keys, Label[] labels) {
            branchTargets.add(dflt);
            branchTargets.addAll(List.of(labels));
            instructions.add(() -> switchJump(dflt, labels));
        }

        private void switchJump(Label dflt, Label... labels) {
            pop(1);
            var snapshot = List.copyOf(stack);
            pendingStacks.put(dflt, snapshot);
            for (var label : labels) pendingStacks.put(label, snapshot);
            assigned.clear();
        }

        @Override
        public void visitVarInsn(int opcode, int varIndex) {
            instructions.add(() -> {
                switch (opcode) {
                    case Opcodes.ALOAD -> stack.add(locals.getOrDefault(varIndex, Value.UNKNOWN));
                    case Opcodes.ILOAD, Opcodes.FLOAD -> push(1);
                    case Opcodes.LLOAD, Opcodes.DLOAD -> push(2);
                    case Opcodes.ASTORE -> {
                        locals.put(varIndex, pop());
                        assigned.add(varIndex);
                    }
                    case Opcodes.ISTORE, Opcodes.FSTORE -> pop(1);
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
                } else if (value instanceof String) {
                    stack.add(Value.ofType("Ljava/lang/String;"));
                } else if (value instanceof ConstantDynamic dynamic) {
                    push(Type.getType(dynamic.getDescriptor()).getSize());
                } else push(value instanceof Long || value instanceof Double ? 2 : 1);
            });
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            instructions.add(() -> {
                switch (opcode) {
                    case Opcodes.NEW -> stack.add(Value.ofType("L" + type + ";"));
                    case Opcodes.CHECKCAST -> {
                        if (!stack.isEmpty()) {
                            var value = stack.removeLast();
                            // 向上的泛型引用转型会丢失匿名类的泛型签名（Kotlin 编译器会插入该检查），保留更具体的类型。
                            stack.add(REFERENCE_TYPES.contains(type) ? value : value.withType(type));
                        }
                    }
                    case Opcodes.ANEWARRAY, Opcodes.INSTANCEOF -> effect(1, 1);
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
                switch (opcode) {
                    case Opcodes.GETSTATIC -> {
                        var primitive = "TYPE".equals(name) ? PRIMITIVE_TYPE_FIELDS.get(owner) : null;
                        if (primitive != null) stack.add(new Value(null, primitive, null));
                        else pushTyped(descriptor);
                    }
                    case Opcodes.PUTSTATIC -> pop(Type.getType(descriptor).getSize());
                    case Opcodes.GETFIELD -> {
                        pop(1);
                        pushTyped(descriptor);
                    }
                    case Opcodes.PUTFIELD -> pop(Type.getType(descriptor).getSize() + 1);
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
                if (opcode != Opcodes.INVOKESPECIAL) {
                    var ownerRules = rules.get(owner);
                    if (ownerRules != null) {
                        var signature = signature(name, descriptor);
                        for (var rule : ownerRules) {
                            if (rule.signature().equals(signature)) {
                                collect(rule, values);
                                break;
                            }
                        }
                    }
                }
                pushTyped(Type.getReturnType(descriptor).getDescriptor());
            });
        }

        private void collect(Rule rule, Value[] values) {
            String source = null;
            String classTarget = null;
            String reference = null;
            for (var entry : rule.roles().entrySet()) {
                var value = values[entry.getKey()];
                switch (entry.getValue()) {
                    case SUPPLIER_SOURCE -> source = orUnresolved(value.supplier());
                    case OBJECT_SOURCE -> source = orUnresolved(value.descriptor());
                    case CLASS_TARGET -> classTarget = orUnresolved(value.literal());
                    case REFERENCE -> reference = orUnresolved(internalName(value.descriptor()));
                }
            }
            if (source == null && classTarget == null && reference == null) return;
            calls.add(new CallSite(location + ":" + line, source, classTarget, reference));
        }

        private static @Nullable String internalName(@Nullable String descriptor) {
            if (descriptor == null || descriptor.startsWith("[")) return null;
            var type = Type.getType(descriptor);
            return type.getSort() == Type.OBJECT ? type.getInternalName() : null;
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
