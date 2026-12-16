package io.github.dengchen2020.core.utils.bean;

import io.github.dengchen2020.core.utils.bean.aot.BeanOperation;
import io.github.dengchen2020.core.utils.bean.aot.BeanOperationsRegistry;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.dengchen2020.core.aot.BeanSamples.*;
import static org.junit.jupiter.api.Assertions.*;

class BeanUtilsRuntimeTest {

    @Test
    void jvmCopierRetainsNullAndIgnoredValuesAndEvaluatesSuppliersOnce() {
        var source = new Source();
        var target = new Target();
        var sources = new AtomicInteger();
        var targets = new AtomicInteger();
        BeanUtils.copyProperties(() -> { sources.incrementAndGet(); return source; },
                () -> { targets.incrementAndGet(); return target; }, Set.of("name", "count"));
        assertEquals(1, sources.get());
        assertEquals(1, targets.get());
        assertEquals(0, source.reads);
        assertEquals(0, target.writes);
        assertEquals("旧值", target.getName());
        assertEquals(9, target.getCount());
        assertEquals("保留", target.getAbsent());
        assertEquals(99, target.getMismatch());
        BeanUtils.copyProperties(() -> source, () -> target);
        assertEquals("新值", target.getName());
        assertEquals(12, target.getCount());
        assertSame(BeanCopier.create(Source.class, Target.class, Set.of("name", "count")).getClass(),
                BeanCopier.create(Source.class, Target.class, Set.of("count", "name")).getClass());
        assertNotSame(BeanCopier.create(Source.class, Target.class, Set.of("name")).getClass(),
                BeanCopier.create(Source.class, Target.class, Set.of()).getClass());
    }

    @Test
    void jvmRecordCopierAndNullQueryRetainBehavior() {
        var source = new Source();
        assertEquals(new Result("新值", 12, null, 0, false), BeanUtils.convertValue(() -> source, Result.class));
        assertEquals(new Result(null, 0, null, 0, false), BeanUtils.convertValue(() -> source, Result.class, "name", "count"));
        assertEquals(new Empty(), BeanUtils.convertValue(EmptyBean::new, Empty.class));
        assertEquals(Set.of("absent"), BeanUtils.getNullPropertyNameSet(() -> source));
        assertEquals(Set.of("name", "absent"), BeanUtils.getNullPropertyNameSet(() -> new Result(null, 0, null, 0, false)));
        assertSame(RecordCopier.create(Source.class, Result.class, Set.of("name")).getClass(),
                RecordCopier.create(Source.class, Result.class, Set.of("name")).getClass());
    }

    @Test
    void jvmCopierConvertsPrimitiveAndWrapperToText() {
        var target = new TextTarget();
        BeanUtils.copyProperties(() -> new TextSource(), () -> target);
        assertEquals("42", target.getCount());
        assertEquals("7", target.getBig());
        assertEquals("true", target.getActive());
        assertEquals("中", target.getLetter());
        assertEquals("5", target.getNum());
        assertEquals("123456789", target.getPrice());
        assertEquals("文本", target.getText());

        var nullTarget = new TextTarget();
        BeanUtils.copyProperties(() -> new NullNumberSource(), () -> nullTarget);
        assertEquals("保留", nullTarget.getNum());
        assertEquals("原价", nullTarget.getPrice());
        assertEquals("值", nullTarget.getText());

        assertEquals(new TextResult("42", "7", "true", "中", "5", "123456789", "文本"),
                BeanUtils.convertValue(() -> new TextSource(), TextResult.class));
        assertEquals(new TextResult(null, null, null, null, null, null, "值"),
                BeanUtils.convertValue(() -> new NullNumberSource(), TextResult.class));

        // 反向 String 按对应 parse 方法解析为基本类型/包装类；格式非法时运行期抛出原始异常。
        var backTarget = new TextBackTarget();
        BeanUtils.copyProperties(() -> new TextBackSource(), () -> backTarget);
        assertEquals(42, backTarget.getCount());
        assertEquals(5, backTarget.getNum());
        assertEquals(7L, backTarget.getPrice());
        assertTrue(backTarget.isActive());
        assertEquals('中', backTarget.getLetter());
        assertEquals(1.5, backTarget.getRatio());
        assertEquals(new TextBackResult(42, 5, 7L, true, '中', 1.5),
                BeanUtils.convertValue(() -> new TextBackSource(), TextBackResult.class));
        assertThrows(NumberFormatException.class,
                () -> BeanUtils.copyProperties(() -> new BadTextSource(), () -> new TextBackTarget()));
        assertThrows(NumberFormatException.class,
                () -> BeanUtils.convertValue(() -> new BadTextSource(), TextBackResult.class));
    }

    @Test
    void fullTextConversionMatrixOnJvmFallback() {
        var prim = new PrimitiveSource(true, (byte) 7, (short) 9, '中', 42, 123456789123456789L, 1.5F, 3.25D);
        var primText = new AllTextRecord("true", "7", "9", "中", "42", "123456789123456789", "1.5", "3.25");
        assertEquals(primText, BeanUtils.convertValue(() -> prim, AllTextRecord.class));
        var primCopy = new AllTextTarget();
        BeanUtils.copyProperties(() -> prim, () -> primCopy);
        assertEquals("true", primCopy.getBool());
        assertEquals("7", primCopy.getTiny());
        assertEquals("9", primCopy.getSmall());
        assertEquals("中", primCopy.getLetter());
        assertEquals("42", primCopy.getCount());
        assertEquals("123456789123456789", primCopy.getBig());
        assertEquals("1.5", primCopy.getReal());
        assertEquals("3.25", primCopy.getPrecise());

        var boxed = new Boxed(true, (byte) 7, (short) 9, '中', 42, 123456789123456789L, 1.5F, 3.25D);
        assertEquals(primText, BeanUtils.convertValue(() -> boxed, AllTextRecord.class));
        var boxedCopy = new AllTextTarget();
        BeanUtils.copyProperties(() -> boxed, () -> boxedCopy);
        assertEquals("true", boxedCopy.getBool());
        assertEquals("7", boxedCopy.getTiny());
        assertEquals("9", boxedCopy.getSmall());
        assertEquals("中", boxedCopy.getLetter());
        assertEquals("42", boxedCopy.getCount());
        assertEquals("123456789123456789", boxedCopy.getBig());
        assertEquals("1.5", boxedCopy.getReal());
        assertEquals("3.25", boxedCopy.getPrecise());

        var nullBoxed = new Boxed(null, null, null, null, null, null, null, null);
        var nullCopy = new AllTextTarget();
        BeanUtils.copyProperties(() -> nullBoxed, () -> nullCopy);
        for (var value : java.util.List.of(nullCopy.getBool(), nullCopy.getTiny(), nullCopy.getSmall(), nullCopy.getLetter(),
                nullCopy.getCount(), nullCopy.getBig(), nullCopy.getReal(), nullCopy.getPrecise())) {
            assertEquals("保留", value);
        }
        assertEquals(new AllTextRecord(null, null, null, null, null, null, null, null),
                BeanUtils.convertValue(() -> nullBoxed, AllTextRecord.class));

        var text = new AllTextSource();
        var primTarget = new PrimitiveTarget();
        BeanUtils.copyProperties(() -> text, () -> primTarget);
        assertTrue(primTarget.isBool());
        assertEquals((byte) 7, primTarget.getTiny());
        assertEquals((short) 9, primTarget.getSmall());
        assertEquals('中', primTarget.getLetter());
        assertEquals(42, primTarget.getCount());
        assertEquals(123456789123456789L, primTarget.getBig());
        assertEquals(1.5F, primTarget.getReal());
        assertEquals(3.25D, primTarget.getPrecise());
        var boxedTarget = new BoxedTarget();
        BeanUtils.copyProperties(() -> text, () -> boxedTarget);
        assertEquals(Boolean.TRUE, boxedTarget.getBool());
        assertEquals((byte) 7, boxedTarget.getTiny());
        assertEquals((short) 9, boxedTarget.getSmall());
        assertEquals('中', boxedTarget.getLetter());
        assertEquals(42, boxedTarget.getCount());
        assertEquals(123456789123456789L, boxedTarget.getBig());
        assertEquals(1.5F, boxedTarget.getReal());
        assertEquals(3.25D, boxedTarget.getPrecise());
        assertEquals(new Primitives(true, (byte) 7, (short) 9, '中', 42, 123456789123456789L, 1.5F, 3.25D),
                BeanUtils.convertValue(() -> text, Primitives.class));
        assertEquals(new Boxed(true, (byte) 7, (short) 9, '中', 42, 123456789123456789L, 1.5F, 3.25D),
                BeanUtils.convertValue(() -> text, Boxed.class));

        assertEquals(new Primitives(true, (byte) -128, (short) 32767, 'x', Integer.MIN_VALUE, Long.MAX_VALUE, 1500.0F, -0.0D),
                BeanUtils.convertValue(EdgeTextSource::new, Primitives.class));
        var special = BeanUtils.convertValue(SpecialTextSource::new, Primitives.class);
        assertFalse(special.bool());
        assertTrue(Float.isNaN(special.real()));
        assertEquals(Double.POSITIVE_INFINITY, special.precise());
        assertEquals((byte) 0, special.tiny());
        assertEquals((short) 0, special.small());
        assertEquals('\0', special.letter());
        assertEquals(0, special.count());
        assertEquals(0L, special.big());
        assertFalse(BeanUtils.convertValue(BooleanTextSource::new, Primitives.class).bool());
        assertEquals('x', BeanUtils.convertValue(MultiCharSource::new, Primitives.class).letter());

        var ignoredTarget = new PrimitiveTarget();
        ignoredTarget.setCount(99);
        BeanUtils.copyProperties(() -> text, () -> ignoredTarget, Set.of("count"));
        assertEquals(99, ignoredTarget.getCount());
        assertTrue(ignoredTarget.isBool());
        assertEquals(0, BeanUtils.convertValue(() -> text, Primitives.class, Set.of("count")).count());
        var ignoredText = new AllTextTarget();
        BeanUtils.copyProperties(() -> prim, () -> ignoredText, Set.of("count", "tiny"));
        assertEquals("保留", ignoredText.getCount());
        assertEquals("保留", ignoredText.getTiny());
        assertEquals("true", ignoredText.getBool());

        // String 源为 null：copy 保留目标原值、Record 组件取零值；基本类型零值转为对应字符串
        var nullTextTarget = new PrimitiveTarget();
        nullTextTarget.setCount(99);
        nullTextTarget.setLetter('?');
        BeanUtils.copyProperties(NullTextSource::new, () -> nullTextTarget);
        assertEquals(99, nullTextTarget.getCount());
        assertEquals('?', nullTextTarget.getLetter());
        assertFalse(nullTextTarget.isBool());
        assertEquals(new Primitives(false, (byte) 0, (short) 0, '\0', 0, 0L, 0F, 0D),
                BeanUtils.convertValue(NullTextSource::new, Primitives.class));
        assertEquals(new AllTextRecord("false", "0", "0", "\0", "0", "0", "0.0", "0.0"),
                BeanUtils.convertValue(() -> new PrimitiveSource(false, (byte) 0, (short) 0, '\0', 0, 0L, 0F, 0D),
                        AllTextRecord.class));
    }

    @Test
    void invalidTextConversionsOnJvmFallbackThrowOriginalExceptions() {
        assertThrows(NumberFormatException.class,
                () -> BeanUtils.copyProperties(BadIntSource::new, PrimitiveTarget::new));
        assertThrows(NumberFormatException.class,
                () -> BeanUtils.convertValue(BadIntSource::new, Primitives.class));
        assertThrows(NumberFormatException.class,
                () -> BeanUtils.copyProperties(BadLongSource::new, PrimitiveTarget::new));
        assertThrows(NumberFormatException.class,
                () -> BeanUtils.copyProperties(BadByteSource::new, PrimitiveTarget::new));
        assertThrows(NumberFormatException.class,
                () -> BeanUtils.convertValue(BadByteSource::new, Primitives.class));
        assertThrows(NumberFormatException.class,
                () -> BeanUtils.copyProperties(BadShortSource::new, PrimitiveTarget::new));
        assertThrows(NumberFormatException.class,
                () -> BeanUtils.copyProperties(BadFloatSource::new, PrimitiveTarget::new));
        assertThrows(NumberFormatException.class,
                () -> BeanUtils.copyProperties(BadDoubleSource::new, PrimitiveTarget::new));
        assertThrows(StringIndexOutOfBoundsException.class,
                () -> BeanUtils.copyProperties(EmptyCharSource::new, PrimitiveTarget::new));
        assertThrows(StringIndexOutOfBoundsException.class,
                () -> BeanUtils.convertValue(EmptyCharSource::new, Primitives.class));
    }

    @Test
    void sameTypeMatrixOnJvmFallback() {
        var source = new SameSource();
        var copy = new SameTarget();
        BeanUtils.copyProperties(() -> source, () -> copy);
        assertTrue(copy.isBool());
        assertEquals((byte) -7, copy.getTiny());
        assertEquals((short) -9, copy.getSmall());
        assertEquals('同', copy.getLetter());
        assertEquals(123, copy.getCount());
        assertEquals(-123456789123456789L, copy.getBig());
        assertEquals(-0.5F, copy.getReal());
        assertEquals(6.25D, copy.getPrecise());
        assertEquals(Boolean.TRUE, copy.getBoxedBool());
        assertEquals(Byte.valueOf((byte) 7), copy.getBoxedTiny());
        assertEquals(Short.valueOf((short) 9), copy.getBoxedSmall());
        assertEquals(Character.valueOf('包'), copy.getBoxedLetter());
        assertEquals(Integer.valueOf(456), copy.getBoxedCount());
        assertEquals(Long.valueOf(987654321098765432L), copy.getBoxedBig());
        assertEquals(Float.valueOf(2.5F), copy.getBoxedReal());
        assertEquals(Double.valueOf(-8.75D), copy.getBoxedPrecise());
        assertEquals("same", copy.getText());
        assertEquals("42", copy.getNumericText());
        assertEquals("保留", copy.getNullText());
        assertEquals(java.util.List.of("值"), copy.getValues());

        var expected = new SameRecord(true, (byte) -7, (short) -9, '同', 123, -123456789123456789L, -0.5F, 6.25D,
                true, (byte) 7, (short) 9, '包', 456, 987654321098765432L, 2.5F, -8.75D,
                "same", "42", null, java.util.List.of("值"));
        assertEquals(expected, BeanUtils.convertValue(() -> source, SameRecord.class));

        var wrapTarget = new WrapTarget();
        BeanUtils.copyProperties(WrapSource::new, () -> wrapTarget);
        assertEquals(Integer.valueOf(7), wrapTarget.getCount());
        assertEquals(8, wrapTarget.getNum());
        assertEquals(Long.valueOf(9L), wrapTarget.getBig());
        assertEquals(10L, wrapTarget.getBoxedBig());

        var objectTarget = new ObjectTarget();
        BeanUtils.copyProperties(() -> source, () -> objectTarget);
        assertEquals("same", objectTarget.getText());
        assertEquals("序列", objectTarget.getSeq());
        var objectCopy = new ObjectTarget();
        BeanUtils.copyProperties(ObjectSource::new, () -> objectCopy);
        assertEquals("对象", objectCopy.getText());
        assertEquals("保留", objectCopy.getSeq());
        var textTarget = new TextTarget();
        BeanUtils.copyProperties(ObjectSource::new, () -> textTarget);
        assertEquals("旧", textTarget.getText());

        var mixed = new MixedTextSource();
        var mixedCopy = new MixedTextTarget();
        BeanUtils.copyProperties(() -> mixed, () -> mixedCopy);
        assertEquals("42", mixedCopy.getCount());
        assertEquals(5, mixedCopy.getNumber());
        assertEquals("文本", mixedCopy.getText());
        assertEquals(7L, mixedCopy.getBig());
        assertEquals(Integer.valueOf(9), mixedCopy.getBoxed());
        assertEquals(new MixedTextRecord("42", 5, "文本", 7L, 9),
                BeanUtils.convertValue(() -> mixed, MixedTextRecord.class));

        var nullBoxed = new Boxed(null, null, null, null, null, null, null, null);
        assertEquals(nullBoxed, BeanUtils.convertValue(() -> nullBoxed, Boxed.class));
    }

    @Test
    void recordMisuseStillFailsOnJvmWithoutAot() {
        assertThrows(IllegalArgumentException.class,
                () -> BeanUtils.copyProperties(Source::new, Empty::new));
    }

    @Test
    void independentJvmProcessesCheckNativeGuardAndAotJvmFallback() throws Exception {
        runProbe("-Dspring.aot.enabled=false", "jvm");
        runProbe("-Dspring.aot.enabled=true", "jvm");
        // 仅模拟 NativeDetector 的系统属性分支，不冒充真实原生镜像运行验收。
        runProbe("-Dorg.graalvm.nativeimage.imagecode=runtime", "native");
    }

    private static void runProbe(String property, String mode) throws Exception {
        String executable = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        var process = new ProcessBuilder(executable, property, "-cp", System.getProperty("java.class.path"),
                BoundaryProbe.class.getName(), mode).redirectErrorStream(true).start();
        try {
            assertTrue(process.waitFor(60, TimeUnit.SECONDS));
            var output = new String(process.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertEquals(0, process.exitValue(), output);
        } finally {
            if (process.isAlive()) process.destroyForcibly();
        }
    }

    @org.jspecify.annotations.NullMarked
    public static class BoundaryProbe {
        static void main(String[] args) {
            boolean nativeMode = args[0].equals("native");
            var source = new Source();
            var target = new Target();
            if (nativeMode) {
                assertThrows(IllegalStateException.class, () -> BeanUtils.copyProperties(() -> source, () -> target));
                assertThrows(IllegalStateException.class, () -> BeanUtils.convertValue(() -> source, Result.class));
                assertThrows(IllegalStateException.class, () -> BeanUtils.getNullPropertyNames(() -> source));
                assertEquals(0, source.reads);
            } else {
                BeanUtils.copyProperties(() -> source, () -> target);
                assertEquals("新值", target.getName());
            }
            var applied = new AtomicInteger();
            BeanUtils.install(new BeanOperationsRegistry(new BeanOperation() {
                public Kind kind() { return Kind.COPY; }
                public Class<?> sourceType() { return Source.class; }
                public Class<?> targetType() { return Target.class; }
                @org.jspecify.annotations.NullMarked
                public Object apply(Object from, @org.jspecify.annotations.Nullable Object to, Set<String> ignored) {
                    applied.incrementAndGet();
                    throw new IllegalArgumentException("生成执行器异常");
                }
            }));
            assertEquals("生成执行器异常", assertThrows(IllegalArgumentException.class,
                    () -> BeanUtils.copyProperties(() -> source, () -> target)).getMessage());
            assertEquals(1, applied.get());
            var child = new Child();
            var childTarget = new ChildTarget();
            if (nativeMode) {
                assertThrows(IllegalStateException.class, () -> BeanUtils.copyProperties(() -> child, () -> target));
                assertThrows(IllegalStateException.class, () -> BeanUtils.copyProperties(() -> source, () -> childTarget));
                assertEquals(0, child.reads);
                assertEquals(0, childTarget.writes);
            } else {
                BeanUtils.copyProperties(() -> child, () -> target);
                BeanUtils.copyProperties(() -> source, () -> childTarget);
                assertEquals("新值", target.getName());
                assertEquals("新值", childTarget.getName());
            }
            assertEquals(1, applied.get()); // 未命中精确类型时，不能调用父类对应的生成操作。
            if (nativeMode) {
                assertThrows(IllegalStateException.class, () -> BeanUtils.convertValue(() -> source, Result.class));
                assertThrows(IllegalStateException.class, () -> BeanUtils.copyProperties(() -> source, Empty::new));
            } else {
                assertThrows(IllegalArgumentException.class, () -> BeanUtils.copyProperties(() -> source, Empty::new));
                assertEquals("新值", BeanUtils.convertValue(() -> source, Result.class).name());
                assertEquals(Set.of("absent"), BeanUtils.getNullPropertyNameSet(() -> source));
            }
            System.out.println("BeanUtils 边界验证通过：" + args[0]);
        }
    }
}
