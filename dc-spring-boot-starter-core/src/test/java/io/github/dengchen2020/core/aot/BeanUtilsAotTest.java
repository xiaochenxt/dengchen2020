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
    void textConversionsCompileAndRun() throws Exception {
        var descriptor = BeanOperationDescriptor.create(Kind.COPY, TextSource.class, TextTarget.class);
        var code = BeanOperationSourceGenerator.source(descriptor, BeanOperationSourceGenerator.className(descriptor));
        assertTrue(code.contains("Integer.toString(v"), code);
        assertTrue(code.contains("Character.toString(v"), code);
        assertTrue(code.contains("String.valueOf(v"), code);

        var target = new TextTarget();
        operation(Kind.COPY, TextSource.class, TextTarget.class).apply(new TextSource(), target, Set.of());
        assertEquals("42", target.getCount());
        assertEquals("7", target.getBig());
        assertEquals("true", target.getActive());
        assertEquals("中", target.getLetter());
        assertEquals("5", target.getNum());
        assertEquals("123456789", target.getPrice());
        assertEquals("文本", target.getText());

        var nullTarget = new TextTarget();
        operation(Kind.COPY, NullNumberSource.class, TextTarget.class).apply(new NullNumberSource(), nullTarget, Set.of());
        assertEquals("保留", nullTarget.getNum());
        assertEquals("原价", nullTarget.getPrice());
        assertEquals("值", nullTarget.getText());

        assertEquals(new TextResult("42", "7", "true", "中", "5", "123456789", "文本"),
                operation(Kind.RECORD, TextSource.class, TextResult.class).apply(new TextSource(), null, Set.of()));
        assertEquals(new TextResult(null, null, null, null, null, null, "值"),
                operation(Kind.RECORD, NullNumberSource.class, TextResult.class)
                        .apply(new NullNumberSource(), null, Set.of()));

        // 反向 String 按对应 parse 方法解析为基本类型/包装类；格式非法时运行期抛出原始异常。
        var backDescriptor = BeanOperationDescriptor.create(Kind.COPY, TextBackSource.class, TextBackTarget.class);
        var backCode = BeanOperationSourceGenerator.source(backDescriptor, BeanOperationSourceGenerator.className(backDescriptor));
        assertTrue(backCode.contains("Integer.parseInt(v"), backCode);
        assertTrue(backCode.contains(".charAt(0)"), backCode);
        var backTarget = new TextBackTarget();
        operation(Kind.COPY, TextBackSource.class, TextBackTarget.class).apply(new TextBackSource(), backTarget, Set.of());
        assertEquals(42, backTarget.getCount());
        assertEquals(5, backTarget.getNum());
        assertEquals(7L, backTarget.getPrice());
        assertTrue(backTarget.isActive());
        assertEquals('中', backTarget.getLetter());
        assertEquals(1.5, backTarget.getRatio());
        assertEquals(new TextBackResult(42, 5, 7L, true, '中', 1.5),
                operation(Kind.RECORD, TextBackSource.class, TextBackResult.class)
                        .apply(new TextBackSource(), null, Set.of()));

        var badCopy = operation(Kind.COPY, BadTextSource.class, TextBackTarget.class);
        assertThrows(NumberFormatException.class, () -> badCopy.apply(new BadTextSource(), new TextBackTarget(), Set.of()));
        var badRecord = operation(Kind.RECORD, BadTextSource.class, TextBackResult.class);
        assertThrows(NumberFormatException.class, () -> badRecord.apply(new BadTextSource(), null, Set.of()));
    }

    @Test
    void fullTextConversionMatrixCompilesAndRuns() throws Exception {
        var prim = new PrimitiveSource(true, (byte) 7, (short) 9, '中', 42, 123456789123456789L, 1.5F, 3.25D);
        var primText = new AllTextRecord("true", "7", "9", "中", "42", "123456789123456789", "1.5", "3.25");
        assertEquals(primText, operation(Kind.RECORD, PrimitiveSource.class, AllTextRecord.class).apply(prim, null, Set.of()));
        var primCopy = new AllTextTarget();
        operation(Kind.COPY, PrimitiveSource.class, AllTextTarget.class).apply(prim, primCopy, Set.of());
        assertEquals("true", primCopy.getBool());
        assertEquals("7", primCopy.getTiny());
        assertEquals("9", primCopy.getSmall());
        assertEquals("中", primCopy.getLetter());
        assertEquals("42", primCopy.getCount());
        assertEquals("123456789123456789", primCopy.getBig());
        assertEquals("1.5", primCopy.getReal());
        assertEquals("3.25", primCopy.getPrecise());

        var boxed = new Boxed(true, (byte) 7, (short) 9, '中', 42, 123456789123456789L, 1.5F, 3.25D);
        assertEquals(primText, operation(Kind.RECORD, Boxed.class, AllTextRecord.class).apply(boxed, null, Set.of()));
        var boxedCopy = new AllTextTarget();
        operation(Kind.COPY, Boxed.class, AllTextTarget.class).apply(boxed, boxedCopy, Set.of());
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
        operation(Kind.COPY, Boxed.class, AllTextTarget.class).apply(nullBoxed, nullCopy, Set.of());
        for (var value : List.of(nullCopy.getBool(), nullCopy.getTiny(), nullCopy.getSmall(), nullCopy.getLetter(),
                nullCopy.getCount(), nullCopy.getBig(), nullCopy.getReal(), nullCopy.getPrecise())) {
            assertEquals("保留", value);
        }
        assertEquals(new AllTextRecord(null, null, null, null, null, null, null, null),
                operation(Kind.RECORD, Boxed.class, AllTextRecord.class).apply(nullBoxed, null, Set.of()));

        var text = new AllTextSource();
        var primTarget = new PrimitiveTarget();
        operation(Kind.COPY, AllTextSource.class, PrimitiveTarget.class).apply(text, primTarget, Set.of());
        assertTrue(primTarget.isBool());
        assertEquals((byte) 7, primTarget.getTiny());
        assertEquals((short) 9, primTarget.getSmall());
        assertEquals('中', primTarget.getLetter());
        assertEquals(42, primTarget.getCount());
        assertEquals(123456789123456789L, primTarget.getBig());
        assertEquals(1.5F, primTarget.getReal());
        assertEquals(3.25D, primTarget.getPrecise());
        var boxedTarget = new BoxedTarget();
        operation(Kind.COPY, AllTextSource.class, BoxedTarget.class).apply(text, boxedTarget, Set.of());
        assertEquals(Boolean.TRUE, boxedTarget.getBool());
        assertEquals((byte) 7, boxedTarget.getTiny());
        assertEquals((short) 9, boxedTarget.getSmall());
        assertEquals('中', boxedTarget.getLetter());
        assertEquals(42, boxedTarget.getCount());
        assertEquals(123456789123456789L, boxedTarget.getBig());
        assertEquals(1.5F, boxedTarget.getReal());
        assertEquals(3.25D, boxedTarget.getPrecise());
        assertEquals(new Primitives(true, (byte) 7, (short) 9, '中', 42, 123456789123456789L, 1.5F, 3.25D),
                operation(Kind.RECORD, AllTextSource.class, Primitives.class).apply(text, null, Set.of()));
        assertEquals(new Boxed(true, (byte) 7, (short) 9, '中', 42, 123456789123456789L, 1.5F, 3.25D),
                operation(Kind.RECORD, AllTextSource.class, Boxed.class).apply(text, null, Set.of()));

        assertEquals(new Primitives(true, (byte) -128, (short) 32767, 'x', Integer.MIN_VALUE, Long.MAX_VALUE, 1500.0F, -0.0D),
                operation(Kind.RECORD, EdgeTextSource.class, Primitives.class).apply(new EdgeTextSource(), null, Set.of()));
        var special = (Primitives) operation(Kind.RECORD, SpecialTextSource.class, Primitives.class)
                .apply(new SpecialTextSource(), null, Set.of());
        assertFalse(special.bool());
        assertTrue(Float.isNaN(special.real()));
        assertEquals(Double.POSITIVE_INFINITY, special.precise());
        assertEquals((byte) 0, special.tiny());
        assertEquals((short) 0, special.small());
        assertEquals('\0', special.letter());
        assertEquals(0, special.count());
        assertEquals(0L, special.big());
        assertFalse(((Primitives) operation(Kind.RECORD, BooleanTextSource.class, Primitives.class)
                .apply(new BooleanTextSource(), null, Set.of())).bool());
        assertEquals('x', ((Primitives) operation(Kind.RECORD, MultiCharSource.class, Primitives.class)
                .apply(new MultiCharSource(), null, Set.of())).letter());

        var ignoredTarget = new PrimitiveTarget();
        ignoredTarget.setCount(99);
        operation(Kind.COPY, AllTextSource.class, PrimitiveTarget.class).apply(text, ignoredTarget, Set.of("count"));
        assertEquals(99, ignoredTarget.getCount());
        assertTrue(ignoredTarget.isBool());
        assertEquals(0, ((Primitives) operation(Kind.RECORD, AllTextSource.class, Primitives.class)
                .apply(text, null, Set.of("count"))).count());
        var ignoredText = new AllTextTarget();
        operation(Kind.COPY, PrimitiveSource.class, AllTextTarget.class).apply(prim, ignoredText, Set.of("count", "tiny"));
        assertEquals("保留", ignoredText.getCount());
        assertEquals("保留", ignoredText.getTiny());
        assertEquals("true", ignoredText.getBool());

        // String 源为 null：copy 保留目标原值、Record 组件取零值；基本类型零值转为对应字符串
        var nullTextTarget = new PrimitiveTarget();
        nullTextTarget.setCount(99);
        nullTextTarget.setLetter('?');
        operation(Kind.COPY, NullTextSource.class, PrimitiveTarget.class).apply(new NullTextSource(), nullTextTarget, Set.of());
        assertEquals(99, nullTextTarget.getCount());
        assertEquals('?', nullTextTarget.getLetter());
        assertFalse(nullTextTarget.isBool());
        assertEquals(new Primitives(false, (byte) 0, (short) 0, '\0', 0, 0L, 0F, 0D),
                operation(Kind.RECORD, NullTextSource.class, Primitives.class).apply(new NullTextSource(), null, Set.of()));
        assertEquals(new AllTextRecord("false", "0", "0", "\0", "0", "0", "0.0", "0.0"),
                operation(Kind.RECORD, PrimitiveSource.class, AllTextRecord.class)
                        .apply(new PrimitiveSource(false, (byte) 0, (short) 0, '\0', 0, 0L, 0F, 0D), null, Set.of()));
    }

    @Test
    void invalidTextConversionsThrowOriginalExceptions() {
        assertThrows(NumberFormatException.class, () -> operation(Kind.COPY, BadIntSource.class, PrimitiveTarget.class)
                .apply(new BadIntSource(), new PrimitiveTarget(), Set.of()));
        assertThrows(NumberFormatException.class, () -> operation(Kind.RECORD, BadIntSource.class, Primitives.class)
                .apply(new BadIntSource(), null, Set.of()));
        assertThrows(NumberFormatException.class, () -> operation(Kind.COPY, BadLongSource.class, PrimitiveTarget.class)
                .apply(new BadLongSource(), new PrimitiveTarget(), Set.of()));
        assertThrows(NumberFormatException.class, () -> operation(Kind.COPY, BadByteSource.class, PrimitiveTarget.class)
                .apply(new BadByteSource(), new PrimitiveTarget(), Set.of()));
        assertThrows(NumberFormatException.class, () -> operation(Kind.RECORD, BadByteSource.class, Primitives.class)
                .apply(new BadByteSource(), null, Set.of()));
        assertThrows(NumberFormatException.class, () -> operation(Kind.COPY, BadShortSource.class, PrimitiveTarget.class)
                .apply(new BadShortSource(), new PrimitiveTarget(), Set.of()));
        assertThrows(NumberFormatException.class, () -> operation(Kind.COPY, BadFloatSource.class, PrimitiveTarget.class)
                .apply(new BadFloatSource(), new PrimitiveTarget(), Set.of()));
        assertThrows(NumberFormatException.class, () -> operation(Kind.COPY, BadDoubleSource.class, PrimitiveTarget.class)
                .apply(new BadDoubleSource(), new PrimitiveTarget(), Set.of()));
        assertThrows(StringIndexOutOfBoundsException.class, () -> operation(Kind.COPY, EmptyCharSource.class, PrimitiveTarget.class)
                .apply(new EmptyCharSource(), new PrimitiveTarget(), Set.of()));
        assertThrows(StringIndexOutOfBoundsException.class, () -> operation(Kind.RECORD, EmptyCharSource.class, Primitives.class)
                .apply(new EmptyCharSource(), null, Set.of()));
    }

    @Test
    void sameTypeMatrixCompilesAndRuns() throws Exception {
        var source = new SameSource();
        var copy = new SameTarget();
        operation(Kind.COPY, SameSource.class, SameTarget.class).apply(source, copy, Set.of());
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
        assertEquals(List.of("值"), copy.getValues());

        var expected = new SameRecord(true, (byte) -7, (short) -9, '同', 123, -123456789123456789L, -0.5F, 6.25D,
                true, (byte) 7, (short) 9, '包', 456, 987654321098765432L, 2.5F, -8.75D,
                "same", "42", null, List.of("值"));
        assertEquals(expected, operation(Kind.RECORD, SameSource.class, SameRecord.class).apply(source, null, Set.of()));

        var wrapTarget = new WrapTarget();
        operation(Kind.COPY, WrapSource.class, WrapTarget.class).apply(new WrapSource(), wrapTarget, Set.of());
        assertEquals(Integer.valueOf(7), wrapTarget.getCount());
        assertEquals(8, wrapTarget.getNum());
        assertEquals(Long.valueOf(9L), wrapTarget.getBig());
        assertEquals(10L, wrapTarget.getBoxedBig());

        var objectTarget = new ObjectTarget();
        operation(Kind.COPY, SameSource.class, ObjectTarget.class).apply(source, objectTarget, Set.of());
        assertEquals("same", objectTarget.getText());
        assertEquals("序列", objectTarget.getSeq());
        var objectCopy = new ObjectTarget();
        operation(Kind.COPY, ObjectSource.class, ObjectTarget.class).apply(new ObjectSource(), objectCopy, Set.of());
        assertEquals("对象", objectCopy.getText());
        assertEquals("保留", objectCopy.getSeq());
        var textTarget = new TextTarget();
        operation(Kind.COPY, ObjectSource.class, TextTarget.class).apply(new ObjectSource(), textTarget, Set.of());
        assertEquals("旧", textTarget.getText());

        var mixed = new MixedTextSource();
        var mixedCopy = new MixedTextTarget();
        operation(Kind.COPY, MixedTextSource.class, MixedTextTarget.class).apply(mixed, mixedCopy, Set.of());
        assertEquals("42", mixedCopy.getCount());
        assertEquals(5, mixedCopy.getNumber());
        assertEquals("文本", mixedCopy.getText());
        assertEquals(7L, mixedCopy.getBig());
        assertEquals(Integer.valueOf(9), mixedCopy.getBoxed());
        assertEquals(new MixedTextRecord("42", 5, "文本", 7L, 9),
                operation(Kind.RECORD, MixedTextSource.class, MixedTextRecord.class).apply(mixed, null, Set.of()));

        var nullBoxed = new Boxed(null, null, null, null, null, null, null, null);
        assertEquals(nullBoxed, operation(Kind.RECORD, Boxed.class, Boxed.class).apply(nullBoxed, null, Set.of()));
    }

    @Test
    void generatedOperationsAreStatelessFastAndTerminate() throws Exception {
        var copy = operation(Kind.COPY, SameSource.class, SameTarget.class);
        var record = operation(Kind.RECORD, SameSource.class, SameRecord.class);
        var textCopy = operation(Kind.COPY, AllTextSource.class, PrimitiveTarget.class);
        var expectedRecord = new SameRecord(true, (byte) -7, (short) -9, '同', 123, -123456789123456789L,
                -0.5F, 6.25D, true, (byte) 7, (short) 9, '包', 456, 987654321098765432L, 2.5F, -8.75D,
                "same", "42", null, List.of("值"));
        var source = new SameSource();
        var target = new SameTarget();
        var text = new AllTextSource();
        var primTarget = new PrimitiveTarget();
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(30), () -> {
            var started = System.nanoTime();
            for (int i = 0; i < 10_000; i++) {
                copy.apply(source, target, Set.of());
                assertEquals(expectedRecord, record.apply(source, null, Set.of()));
                textCopy.apply(text, primTarget, Set.of());
                assertEquals(42, primTarget.getCount());
            }
            var elapsed = java.time.Duration.ofNanos(System.nanoTime() - started);
            assertEquals("same", target.getText());
            assertEquals((byte) -7, target.getTiny());
            assertEquals("保留", target.getNullText());
            assertEquals((short) 9, primTarget.getSmall());
            assertTrue(elapsed.compareTo(java.time.Duration.ofSeconds(15)) < 0, "生成代码调用耗时过长：" + elapsed);
        });

        var cyclic = new NodeSource();
        cyclic.setName("环");
        cyclic.setNext(cyclic);
        var nodeCopy = operation(Kind.COPY, NodeSource.class, NodeSource.class);
        var nodeTarget = new NodeSource();
        assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), () -> {
            nodeCopy.apply(cyclic, nodeTarget, Set.of());
            assertEquals("环", nodeTarget.getName());
            assertSame(cyclic, nodeTarget.getNext());
            nodeCopy.apply(cyclic, cyclic, Set.of());
            assertSame(cyclic, cyclic.getNext());
        });
        var nodeRecorded = (NodeRecord) operation(Kind.RECORD, NodeSource.class, NodeRecord.class)
                .apply(cyclic, null, Set.of());
        assertEquals("环", nodeRecorded.name());
        assertSame(cyclic, nodeRecorded.next());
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
    void checkedExceptionsOnlyWrapWhenDeclared() throws Exception {
        var plain = BeanOperationDescriptor.create(Kind.COPY, Source.class, Target.class);
        var plainCode = BeanOperationSourceGenerator.source(plain, BeanOperationSourceGenerator.className(plain));
        assertFalse(plainCode.contains("try {"), plainCode);
        assertFalse(plainCode.contains("catch ("), plainCode);
        assertTrue(plainCode.contains("\n        return t;\n"), plainCode);
        assertTrue(plainCode.contains("\n            var v0 = s."), plainCode);
        assertFalse(plainCode.contains("\n                    if (!ignored.contains("), plainCode);
        var record = BeanOperationDescriptor.create(Kind.RECORD, Source.class, Result.class);
        assertFalse(BeanOperationSourceGenerator.source(record, BeanOperationSourceGenerator.className(record)).contains("try {"));
        // Record 规范构造器不允许声明 throws，抛出运行期异常时无需包装
        var throwingRecord = BeanOperationDescriptor.create(Kind.RECORD, Source.class, ThrowingRecord.class);
        assertFalse(BeanOperationSourceGenerator.source(throwingRecord, BeanOperationSourceGenerator.className(throwingRecord))
                .contains("try {"));
        var nullReader = BeanOperationDescriptor.create(Kind.NULL_PROPERTIES, Source.class, Object.class);
        assertFalse(BeanOperationSourceGenerator.source(nullReader, BeanOperationSourceGenerator.className(nullReader)).contains("try {"));

        var checkedSource = BeanOperationDescriptor.create(Kind.COPY, CheckedSource.class, Target.class);
        var checkedSourceCode = BeanOperationSourceGenerator.source(checkedSource, BeanOperationSourceGenerator.className(checkedSource));
        assertTrue(checkedSourceCode.contains("try {"), checkedSourceCode);
        assertTrue(checkedSourceCode.contains("} catch (RuntimeException | Error e) {"), checkedSourceCode);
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
