package io.github.dengchen2020.core.aot;

import io.github.dengchen2020.core.utils.bean.BeanUtils;
import io.github.dengchen2020.core.utils.bean.aot.BeanOperation;
import io.github.dengchen2020.core.utils.bean.aot.BeanOperation.Kind;
import io.github.dengchen2020.core.utils.bean.aot.BeanOperationsRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.asm.ClassReader;

import javax.tools.ToolProvider;
import java.io.IOException;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

import static io.github.dengchen2020.core.aot.BeanSamples.*;
import static org.junit.jupiter.api.Assertions.*;

/** 调用点样例仅供字节码扫描，不直接执行。 */
@SuppressWarnings("unused")
public class BeanUtilsAotTest {
    @TempDir Path temporary;
    private int compilation;

    @Test
    void generatedNamesDescribeTypesAndOperations() {
        String prefix = Source.class.getPackageName() + ".";
        assertEquals(prefix + "BeanSamples_Source_To_BeanSamples_Target_BeanCopier__Dc",
                BeanOperationSourceGenerator.className(BeanOperationDescriptor.create(Kind.COPY, Source.class, Target.class)));
        assertEquals(prefix + "BeanSamples_Source_To_BeanSamples_Result_RecordCopier__Dc",
                BeanOperationSourceGenerator.className(BeanOperationDescriptor.create(Kind.RECORD, Source.class, Result.class)));
        assertEquals(prefix + "BeanSamples_Source_NullProperties__Dc",
                BeanOperationSourceGenerator.className(BeanOperationDescriptor.create(Kind.NULL_PROPERTIES, Source.class, Object.class)));
    }

    @Test
    void sameSimpleNamesOnlyAddSequenceNumbers() {
        var names = new java.util.HashSet<String>();
        var first = new BeanOperationDescriptor(Kind.COPY, java.util.Date.class, Target.class, List.of());
        var second = new BeanOperationDescriptor(Kind.COPY, java.sql.Date.class, Target.class, List.of());
        var firstName = BeanOperationSourceGenerator.className(first, names);
        var secondName = BeanOperationSourceGenerator.className(second, names);
        assertEquals(Target.class.getPackageName() + ".Date_To_BeanSamples_Target_BeanCopier__Dc", firstName);
        assertEquals(firstName + "2", secondName);
        assertTrue(BeanOperationSourceGenerator.source(second, secondName)
                .contains("public final class Date_To_BeanSamples_Target_BeanCopier__Dc2 implements BeanOperation"));
    }

    @Test
    void directCallsAreTrackedByActualOperands() throws Exception {
        var calls = scan(ValidCalls.class);
        assertEquals(13, calls.size());
        for (var call : calls) {
            assertEquals(Source.class.getName(), call.source(), call.toString());
            assertEquals(switch (call.kind()) {
                case COPY -> Target.class.getName();
                case RECORD -> Result.class.getName();
                case NULL_PROPERTIES -> Object.class.getName();
            }, call.target());
        }
        assertEquals(3, BeanUtilsAotProcessor.describe(calls, getClass().getClassLoader()).size());
    }

    @Test
    void storedAndDynamicArgumentsRemainUnknown() throws Exception {
        var calls = scan(DynamicCalls.class);
        assertEquals(4, calls.size());
        assertNull(calls.get(0).source());
        assertEquals(Target.class.getName(), calls.get(0).target());
        assertNull(calls.get(1).target());
        assertNull(calls.get(2).source());
        assertNull(calls.get(3).source());
        assertTrue(BeanUtilsAotProcessor.describe(calls, getClass().getClassLoader()).isEmpty());
    }

    @Test
    void knownInvalidTargetFailsEvenWhenSourceIsUnknown() {
        var error = assertThrows(IllegalStateException.class,
                () -> BeanUtilsAotProcessor.describe(scan(InvalidCopy.class), getClass().getClassLoader()));
        assertTrue(error.getMessage().contains("copyProperties 目标是 Record"));
        assertThrows(IllegalStateException.class,
                () -> BeanUtilsAotProcessor.describe(scan(InvalidConvert.class), getClass().getClassLoader()));
        assertThrows(IllegalArgumentException.class,
                () -> BeanOperationDescriptor.create(Kind.COPY, Source.class, BeanSamples.hiddenType()));
        assertThrows(IllegalArgumentException.class,
                () -> BeanOperationDescriptor.validateTarget(Kind.COPY, Record.class));
        assertThrows(IllegalArgumentException.class,
                () -> BeanOperationDescriptor.validateTarget(Kind.RECORD, Record.class));
    }

    @Test
    void sameTypesUseValuesWithoutRedundantCasts() throws Exception {
        for (var descriptor : List.of(
                BeanOperationDescriptor.create(Kind.COPY, Result.class, Target.class),
                BeanOperationDescriptor.create(Kind.RECORD, PrimitiveSource.class, Primitives.class),
                BeanOperationDescriptor.create(Kind.RECORD, Boxed.class, Boxed.class))) {
            var code = BeanOperationSourceGenerator.source(descriptor, BeanOperationSourceGenerator.className(descriptor));
            assertFalse(java.util.regex.Pattern.compile("\\(java\\.lang\\.\\w+\\) v\\d+").matcher(code).find(), code);
        }
        var copy = operation(Kind.COPY, Result.class, Target.class);
        var target = new Target();
        copy.apply(new Result("同类型", 2, null, 3, false), target, Set.of());
        assertEquals("同类型", target.getName());
        assertEquals(2, target.getCount());
        assertEquals(3, target.getMismatch());
        var primitives = new PrimitiveSource(true, (byte) 2, (short) 3, '中', 4, 5L, 6F, 7D);
        assertEquals(new Primitives(true, (byte) 2, (short) 3, '中', 4, 5L, 6F, 7D),
                operation(Kind.RECORD, PrimitiveSource.class, Primitives.class).apply(primitives, null, Set.of()));
        var boxed = new Boxed(true, (byte) 2, (short) 3, '中', 4, 5L, 6F, 7D);
        assertEquals(boxed, operation(Kind.RECORD, Boxed.class, Boxed.class).apply(boxed, null, Set.of()));
    }

    @Test
    void generatedCopySkipsNullIgnoredAndIncompatibleProperties() throws Exception {
        var copy = operation(Kind.COPY, Source.class, Target.class);
        var source = new Source();
        var target = new Target();
        copy.apply(source, target, Set.of("name", "count"));
        assertEquals("旧值", target.getName());
        assertEquals(9, target.getCount());
        assertEquals(0, target.writes);
        assertEquals(0, source.reads);
        assertEquals("保留", target.getAbsent());
        assertEquals(99, target.getMismatch());
        assertEquals("一", ((List<?>) target.getValues()).getFirst());
        copy.apply(source, target, Set.of());
        assertEquals("新值", target.getName());
        assertEquals(12, target.getCount());
        assertEquals(1, source.reads);
        assertEquals(1, target.writes);
    }

    @Test
    void generatedRecordAndNullReadersHandleDefaultsAndEmptyTypes() throws Exception {
        var source = new Source();
        var convert = operation(Kind.RECORD, Source.class, Result.class);
        assertEquals(new Result("新值", 12, null, 0, false), convert.apply(source, null, Set.of()));
        assertEquals(new Result(null, 0, null, 0, false), convert.apply(source, null, Set.of("name", "count")));
        var empty = operation(Kind.RECORD, EmptyBean.class, Empty.class);
        assertEquals(new Empty(), empty.apply(new EmptyBean(), null, Set.of()));
        operation(Kind.COPY, EmptyBean.class, EmptyBean.class).apply(new EmptyBean(), new EmptyBean(), Set.of());
        var reader = operation(Kind.NULL_PROPERTIES, Result.class, Object.class);
        assertEquals(Set.of("name", "absent"), reader.apply(new Result(null, 0, null, 0, false), null, Set.of()));
        var target = new Target();
        operation(Kind.COPY, Result.class, Target.class).apply(new Result("记录", 4, null, 5, true), target, Set.of());
        assertEquals("记录", target.getName());
        assertEquals(4, target.getCount());
        assertEquals(5, target.getMismatch());
    }

    @Test
    void allPrimitiveWrapperPairsCompileAndRun() throws Exception {
        var primitives = new PrimitiveSource(true, (byte) 2, (short) 3, '中', 4, 5L, 6F, 7D);
        var boxed = new Boxed(true, (byte) 2, (short) 3, '中', 4, 5L, 6F, 7D);
        assertEquals(boxed, operation(Kind.RECORD, PrimitiveSource.class, Boxed.class).apply(primitives, null, Set.of()));
        assertEquals(new Primitives(true, (byte) 2, (short) 3, '中', 4, 5L, 6F, 7D),
                operation(Kind.RECORD, Boxed.class, Primitives.class).apply(boxed, null, Set.of()));
        assertEquals(new Primitives(false, (byte) 0, (short) 0, '\0', 0, 0, 0, 0),
                operation(Kind.RECORD, Boxed.class, Primitives.class)
                        .apply(new Boxed(null, null, null, null, null, null, null, null), null, Set.of()));
    }

    @Test
    void registryMatchesOnlyExactTypes() throws Exception {
        var base = operation(Kind.COPY, Source.class, Target.class);
        var baseRegistry = new BeanOperationsRegistry(base);
        assertSame(base, baseRegistry.find(Kind.COPY, Source.class, Target.class));
        assertNull(baseRegistry.find(Kind.COPY, Child.class, Target.class));
        assertNull(baseRegistry.find(Kind.COPY, Source.class, ChildTarget.class));
        assertNull(baseRegistry.find(Kind.RECORD, Source.class, Target.class));
        var child = operation(Kind.COPY, Child.class, Target.class);
        var registry = new BeanOperationsRegistry(base, child);
        assertSame(child, registry.find(Kind.COPY, Child.class, Target.class));
        var target = new Target();
        child.apply(new Child(), target, Set.of());
        assertEquals("新值", target.getName()); // 精确匹配子类不影响复制其继承的属性。

        var left = operation(Kind.COPY, Named.class, Target.class);
        var right = operation(Kind.COPY, AlsoNamed.class, Target.class);
        assertNull(new BeanOperationsRegistry(left).find(Kind.COPY, Ambiguous.class, Target.class));
        assertNull(new BeanOperationsRegistry(left, right).find(Kind.COPY, Ambiguous.class, Target.class));
        var proxy = java.lang.reflect.Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{Named.class}, (_, method, _) -> {
                    throw new UnsupportedOperationException(method.getName());
                });
        assertNull(new BeanOperationsRegistry(left).find(Kind.COPY, proxy.getClass(), Target.class));
        var exact = operation(Kind.COPY, Ambiguous.class, Target.class);
        assertSame(exact, new BeanOperationsRegistry(right, left, exact).find(Kind.COPY, Ambiguous.class, Target.class));
    }

    @Test
    void recordAndNullQueriesDoNotMatchSourceSubclasses() throws Exception {
        var record = operation(Kind.RECORD, Source.class, Result.class);
        var nulls = operation(Kind.NULL_PROPERTIES, Source.class, Object.class);
        var registry = new BeanOperationsRegistry(record, nulls);
        assertSame(record, registry.find(Kind.RECORD, Source.class, Result.class));
        assertSame(nulls, registry.find(Kind.NULL_PROPERTIES, Source.class, Object.class));
        assertNull(registry.find(Kind.RECORD, Child.class, Result.class));
        assertNull(registry.find(Kind.NULL_PROPERTIES, Child.class, Object.class));
    }

    @Test
    void varWithConstructorPreservesActualTypeButVarWithFactoryDoesNot() throws Exception {
        var calls = scan(DeclaredTypeCalls.class);
        assertEquals(3, calls.size());
        assertEquals(Child.class.getName(), calls.get(0).source());
        assertEquals(Source.class.getName(), calls.get(1).source());
        assertEquals(Source.class.getName(), calls.get(2).source());
        var descriptors = BeanUtilsAotProcessor.describe(calls, getClass().getClassLoader());
        assertEquals(2, descriptors.size());
        assertEquals(Child.class, descriptors.getFirst().source());
    }

    @Test
    void generatedUserExceptionsAreNotRetried() throws Exception {
        var source = new ThrowingSource();
        var copy = operation(Kind.COPY, ThrowingSource.class, Target.class);
        assertEquals("getter失败", assertThrows(IllegalStateException.class,
                () -> copy.apply(source, new Target(), Set.of())).getMessage());
        assertEquals(1, source.calls);
        var target = new ThrowingTarget();
        var setterCopy = operation(Kind.COPY, Source.class, ThrowingTarget.class);
        assertThrows(IllegalStateException.class, () -> setterCopy.apply(new Source(), target, Set.of()));
        assertEquals(1, target.calls);
        var checked = operation(Kind.COPY, CheckedSource.class, Target.class);
        assertInstanceOf(IOException.class, assertThrows(IllegalStateException.class,
                () -> checked.apply(new CheckedSource(), new Target(), Set.of())).getCause());
        var record = operation(Kind.RECORD, Source.class, ThrowingRecord.class);
        assertEquals("构造器失败", assertThrows(IllegalStateException.class,
                () -> record.apply(new Source(), null, Set.of())).getMessage());
    }

    private BeanOperation operation(Kind kind, Class<?> source, Class<?> target) throws Exception {
        var descriptor = BeanOperationDescriptor.create(kind, source, target);
        var name = BeanOperationSourceGenerator.className(descriptor);
        var java = BeanOperationSourceGenerator.source(descriptor, name);
        assertFalse(java.contains("java.lang.reflect"));
        assertFalse(java.contains("MethodHandle"));
        var directory = Files.createDirectories(temporary.resolve("compile" + compilation++));
        var file = directory.resolve(name.substring(name.lastIndexOf('.') + 1) + ".java");
        Files.writeString(file, java, StandardCharsets.UTF_8);
        var compiler = ToolProvider.getSystemJavaCompiler();
        assertEquals(0, compiler.run(null, null, null, "-encoding", "UTF-8", "-proc:none", "-classpath",
                System.getProperty("java.class.path"), "-d", directory.toString(), file.toString()), java);
        try (var loader = new URLClassLoader(new java.net.URL[]{directory.toUri().toURL()}, getClass().getClassLoader())) {
            return (BeanOperation) loader.loadClass(name).getConstructor().newInstance();
        }
    }

    private static List<BeanUtilsCallScanner.CallSite> scan(Class<?> type) throws IOException {
        try (var in = type.getResourceAsStream("/" + type.getName().replace('.', '/') + ".class")) {
            var calls = new ArrayList<BeanUtilsCallScanner.CallSite>();
            BeanUtilsCallScanner.scanClass(new ClassReader(java.util.Objects.requireNonNull(in)), calls);
            return calls;
        }
    }

    public static class ValidCalls {
        public void calls(Source source, Target target, boolean flag) {
            Supplier<String> unrelated = () -> "干扰";
            unrelated.get();
            assertEquals("java.lang.String", String.class.getName());
            BeanUtils.copyProperties(() -> source, () -> target);
            BeanUtils.copyProperties(() -> source, () -> target, "name", "count");
            BeanUtils.copyProperties(() -> source, () -> target, Set.of("name"));
            BeanUtils.convertValue(() -> source, Result.class);
            BeanUtils.convertValue(() -> source, Result.class, "name");
            BeanUtils.convertValue(() -> source, Result.class, Set.of("name"));
            BeanUtils.getNullPropertyNames(() -> source);
            BeanUtils.getNullPropertyNameSet(() -> source);
            if (flag) BeanUtils.copyProperties(ValidCalls::source, ValidCalls::target);
            for (int i = 0; i < 2; i++) BeanUtils.copyProperties(() -> source, () -> target);
        }
        public void bound(ValidCalls receiver, Source source, Target target, long wideCapture) {
            BeanUtils.copyProperties(receiver::newSource, receiver::newTarget);
            BeanUtils.copyProperties(Source::new, Target::new);
            BeanUtils.copyProperties(() -> wideCapture > 0 ? source : new Source(), () -> target);
        }
        Source newSource() { return new Source(); }
        Target newTarget() { return new Target(); }
        static Source source() { return new Source(); }
        static Target target() { return new Target(); }
    }

    public static class DeclaredTypeCalls {
        public void calls() {
            var target = new Target();
            var actual = new Child();
            Source widened = new Child();
            var fromFactory = source();
            BeanUtils.copyProperties(() -> actual, () -> target);
            BeanUtils.copyProperties(() -> widened, () -> target);
            BeanUtils.copyProperties(() -> fromFactory, () -> target);
        }

        static Source source() { return new Child(); }
    }

    public static class DynamicCalls {
        public void calls(Supplier<Source> dynamic, Source source, Target target, boolean flag) {
            Supplier<Source> stored = () -> source;
            BeanUtils.copyProperties(stored, () -> target);
            Class<Result> type = Result.class;
            BeanUtils.convertValue(() -> source, type);
            BeanUtils.copyProperties(flag ? () -> source : Source::new, () -> target);
            BeanUtils.copyProperties(dynamic, () -> target);
        }
    }
    public static class InvalidCopy {
        public void call(Supplier<Source> unknown, Result target) { BeanUtils.copyProperties(unknown, () -> target); }
    }
    public static class InvalidConvert {
        @SuppressWarnings({"rawtypes", "unchecked"})
        public void call(Source source) { BeanUtils.convertValue(() -> source, (Class) String.class); }
    }
}
