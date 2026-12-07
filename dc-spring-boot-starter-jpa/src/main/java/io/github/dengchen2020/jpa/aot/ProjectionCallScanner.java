package io.github.dengchen2020.jpa.aot;

import com.querydsl.core.types.EntityPath;
import io.github.dengchen2020.jpa.base.QuerydslJpaRepository;
import io.github.dengchen2020.jpa.base.QuerydslJpaRepositoryExecutor;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.asm.ClassReader;
import org.springframework.asm.ClassVisitor;
import org.springframework.asm.MethodVisitor;
import org.springframework.asm.Opcodes;
import org.springframework.asm.Type;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.type.classreading.SimpleMetadataReaderFactory;
import org.springframework.util.ClassUtils;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * dc-jpa 构建期投影调用扫描器。
 * <p>识别 {@code selectBean}/{@code selectRecord}/{@code selectConstructor} 调用，投影类型取可变参数数组创建之前
 * 最近的类字面量；同时找出仓库接口与 Q 类，用于生成 Q 类字段元数据。</p>
 * <p>spring-core 内置的 ASM 不含数据流分析，因此不做编译期参数个数校验（留给运行期）；按"可变参数数组之前的最近类字面量"
 * 关联可避免额外表达式里的类字面量干扰，多关联出来的类型只会多生成一个无害的投影工厂。</p>
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
final class ProjectionCallScanner {

    static final String SELECT_BEAN = "selectBean";

    static final String SELECT_RECORD = "selectRecord";

    static final String SELECT_CONSTRUCTOR = "selectConstructor";

    private static final Set<String> SELECT_METHODS = Set.of(SELECT_BEAN, SELECT_RECORD, SELECT_CONSTRUCTOR);

    private static final String SELECT_DESCRIPTOR = "(Ljava/lang/Class;[Lcom/querydsl/core/types/Expression;)";

    private static final String CLASS_RETURN_DESCRIPTOR = ")Ljava/lang/Class;";

    private static final String EXPRESSION_INTERNAL_NAME = "com/querydsl/core/types/Expression";

    private static final String REPOSITORY = QuerydslJpaRepository.class.getName();

    private static final String REPOSITORY_EXECUTOR = QuerydslJpaRepositoryExecutor.class.getName();

    private static final String ENTITY_PATH = EntityPath.class.getName();

    private ProjectionCallScanner() {
    }

    /**
     * 投影调用点
     *
     * @param source 调用方类名与方法名
     * @param owner 被调用方法所属类型
     * @param method 被调用方法名
     * @param projectionType 投影类型，无法关联类字面量时为 {@code null}
     */
    record CallSite(String source, String owner, String method, @Nullable String projectionType) {
    }

    /**
     * 扫描结果
     *
     * @param callSites 仓库上的投影调用点
     * @param repositoryTypes 仓库接口
     * @param entityPathTypes Q 类
     */
    record Result(List<CallSite> callSites, Set<String> repositoryTypes, Set<String> entityPathTypes) {
    }

    static Result scan(ClassLoader classLoader, Set<String> basePackages) {
        var resolver = new PathMatchingResourcePatternResolver(classLoader);
        var readerFactory = new SimpleMetadataReaderFactory(classLoader);
        var classNames = new LinkedHashSet<String>();
        var candidates = new ArrayList<CallSite>();
        for (var basePackage : basePackages) {
            var pattern = "classpath*:" + ClassUtils.convertClassNameToResourcePath(basePackage) + "/**/*.class";
            Resource[] resources;
            try {
                resources = resolver.getResources(pattern);
            } catch (IOException e) {
                throw new IllegalStateException("扫描包失败：" + basePackage, e);
            }
            for (var resource : resources) {
                try (var in = resource.getInputStream()) {
                    var reader = new ClassReader(in);
                    classNames.add(reader.getClassName().replace('/', '.'));
                    scanClass(reader, candidates);
                } catch (IOException | RuntimeException ignored) {
                    // 读不到或字节码异常时跳过，运行期由反射兜底
                }
            }
        }
        var repositoryTypes = new LinkedHashSet<String>();
        var entityPathTypes = new LinkedHashSet<String>();
        for (var className : classNames) {
            if (isAssignable(className, REPOSITORY, readerFactory)) repositoryTypes.add(className);
            if (isAssignable(className, ENTITY_PATH, readerFactory)) entityPathTypes.add(className);
        }
        var callSites = candidates.stream()
                .filter(call -> isRepository(call.owner(), readerFactory))
                .toList();
        return new Result(callSites, repositoryTypes, entityPathTypes);
    }

    private static void scanClass(ClassReader reader, List<CallSite> callSites) {
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor, String signature,
                                             String @Nullable [] exceptions) {
                var source = reader.getClassName().replace('/', '.') + "#" + name;
                return new SelectMethodVisitor(source, callSites);
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private sealed interface Event {
    }

    /**
     * 类字面量
     */
    private record Literal(String className) implements Event {
    }

    /**
     * 可变参数数组创建
     */
    private record ArrayStart() implements Event {
    }

    /**
     * 返回 Class 的方法调用，会覆盖栈上的类字面量
     */
    private record ClassCall() implements Event {
    }

    /**
     * 投影方法调用
     */
    private record Select(String owner, String method) implements Event {
    }

    private static final class SelectMethodVisitor extends MethodVisitor {

        private final String source;

        private final List<CallSite> callSites;

        private final List<Event> events = new ArrayList<>();

        private SelectMethodVisitor(String source, List<CallSite> callSites) {
            super(Opcodes.ASM9);
            this.source = source;
            this.callSites = callSites;
        }

        @Override
        public void visitLdcInsn(Object value) {
            if (value instanceof Type type && type.getSort() == Type.OBJECT) {
                events.add(new Literal(type.getClassName()));
            }
            super.visitLdcInsn(value);
        }

        @Override
        public void visitTypeInsn(int opcode, String type) {
            if (opcode == Opcodes.ANEWARRAY && EXPRESSION_INTERNAL_NAME.equals(type)) {
                events.add(new ArrayStart());
            }
            super.visitTypeInsn(opcode, type);
        }

        @Override
        public void visitMethodInsn(int opcode, String owner, String name, String descriptor, boolean isInterface) {
            if (descriptor.endsWith(CLASS_RETURN_DESCRIPTOR)) {
                events.add(new ClassCall());
            } else if (SELECT_METHODS.contains(name) && descriptor.startsWith(SELECT_DESCRIPTOR)) {
                events.add(new Select(owner.replace('/', '.'), name));
            }
            super.visitMethodInsn(opcode, owner, name, descriptor, isInterface);
        }

        @Override
        public void visitEnd() {
            for (var i = 0; i < events.size(); i++) {
                if (events.get(i) instanceof Select(var owner, var method)) {
                    callSites.add(new CallSite(source, owner, method, projectionType(i)));
                }
            }
            super.visitEnd();
        }

        /**
         * 投影类型是压入可变参数数组之前的最近类字面量，额外表达式里的类字面量在数组之后，不会干扰
         */
        private @Nullable String projectionType(int callIndex) {
            var anchor = callIndex;
            for (var i = callIndex - 1; i >= 0; i--) {
                if (events.get(i) instanceof ArrayStart) {
                    anchor = i;
                    break;
                }
            }
            for (var i = anchor - 1; i >= 0; i--) {
                var event = events.get(i);
                if (event instanceof ClassCall) return null;
                if (event instanceof Literal(var className)) return className;
            }
            return null;
        }
    }

    private static boolean isRepository(String owner, SimpleMetadataReaderFactory readerFactory) {
        return isAssignable(owner, REPOSITORY, readerFactory) || isAssignable(owner, REPOSITORY_EXECUTOR, readerFactory);
    }

    /**
     * 基于类元数据判断类型层级中是否包含目标类型，避免加载类
     */
    private static boolean isAssignable(String className, String target, SimpleMetadataReaderFactory readerFactory) {
        return isAssignable(className, target, readerFactory, new HashSet<>());
    }

    private static boolean isAssignable(String className, String target, SimpleMetadataReaderFactory readerFactory,
                                        Set<String> visited) {
        if (className.equals(target)) return true;
        if (!visited.add(className)) return false;
        try {
            var metadata = readerFactory.getMetadataReader(className).getClassMetadata();
            for (var interfaceName : metadata.getInterfaceNames()) {
                if (isAssignable(interfaceName, target, readerFactory, visited)) return true;
            }
            var superClassName = metadata.getSuperClassName();
            return superClassName != null && isAssignable(superClassName, target, readerFactory, visited);
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }
}
