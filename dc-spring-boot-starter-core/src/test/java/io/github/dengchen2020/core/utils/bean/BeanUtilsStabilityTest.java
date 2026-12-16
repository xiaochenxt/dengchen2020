package io.github.dengchen2020.core.utils.bean;

import io.github.dengchen2020.core.aot.BeanSamples.*;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** 稳定性测试：兜底缓存不增长、并发安全、自引用终止、Converter 分支回归。 */
class BeanUtilsStabilityTest {

    @Test
    void repeatedFallbackCallsReuseCopiersWithoutCacheGrowth() {
        assertTimeoutPreemptively(Duration.ofSeconds(30), () -> {
            var source = new SameSource();
            var target = new SameTarget();
            var text = new AllTextSource();
            var expected = expectedSameRecord();
            var expectedPrimitives = new Primitives(
                    true, (byte) 7, (short) 9, '中', 42, 123456789123456789L, 1.5F, 3.25D);
            BeanUtils.copyProperties(() -> source, () -> target);
            assertEquals(expected, BeanUtils.convertValue(() -> source, SameRecord.class));
            BeanUtils.copyProperties(() -> text, PrimitiveTarget::new);
            assertEquals(expectedPrimitives, BeanUtils.convertValue(() -> text, Primitives.class));
            BeanUtils.copyProperties(() -> source, () -> target, Set.of("count"));
            var copies = cacheSize("COPIERS");
            var records = cacheSize("RECORD_COPIERS");

            var started = System.nanoTime();
            for (int i = 0; i < 10_000; i++) {
                BeanUtils.copyProperties(() -> source, () -> target);
                assertEquals(expected, BeanUtils.convertValue(() -> source, SameRecord.class));
            }
            for (int i = 0; i < 2_000; i++) {
                var primTarget = new PrimitiveTarget();
                BeanUtils.copyProperties(() -> text, () -> primTarget);
                assertEquals(42, primTarget.getCount());
                assertEquals(expectedPrimitives, BeanUtils.convertValue(() -> text, Primitives.class));
                // 内容相同的不同 Set 实例必须命中同一缓存键
                BeanUtils.copyProperties(() -> source, () -> target, new HashSet<>(Set.of("count")));
            }
            var elapsed = Duration.ofNanos(System.nanoTime() - started);
            assertEquals("same", target.getText());
            assertEquals("保留", target.getNullText());
            assertTrue(cacheSize("COPIERS") <= copies, "重复调用不应新增 BeanCopier 缓存");
            assertTrue(cacheSize("RECORD_COPIERS") <= records, "重复调用不应新增 RecordCopier 缓存");
            assertTrue(elapsed.compareTo(Duration.ofSeconds(15)) < 0, "兜底拷贝耗时过长：" + elapsed);
        });
    }

    @Test
    void concurrentFallbackCallsAreThreadSafe() throws Exception {
        try (var executor = Executors.newFixedThreadPool(8)) {
            var futures = new ArrayList<java.util.concurrent.Future<?>>();
            for (int t = 0; t < 8; t++) {
                futures.add(executor.submit(() -> {
                    var source = new SameSource();
                    var text = new AllTextSource();
                    var expected = expectedSameRecord();
                    var expectedPrimitives = new Primitives(
                            true, (byte) 7, (short) 9, '中', 42, 123456789123456789L, 1.5F, 3.25D);
                    for (int i = 0; i < 200; i++) {
                        var target = new SameTarget();
                        BeanUtils.copyProperties(() -> source, () -> target);
                        assertEquals("same", target.getText());
                        assertEquals((byte) -7, target.getTiny());
                        assertEquals("保留", target.getNullText());
                        assertEquals(expected, BeanUtils.convertValue(() -> source, SameRecord.class));
                        var primTarget = new PrimitiveTarget();
                        BeanUtils.copyProperties(() -> text, () -> primTarget);
                        assertEquals(42, primTarget.getCount());
                        assertEquals('中', primTarget.getLetter());
                        assertEquals(expectedPrimitives, BeanUtils.convertValue(() -> text, Primitives.class));
                    }
                }));
            }
            for (var future : futures) future.get(30, TimeUnit.SECONDS);
        }
    }

    @Test
    void selfReferentialAndSelfCopyTerminate() {
        assertTimeoutPreemptively(Duration.ofSeconds(10), () -> {
            var cyclic = new NodeSource();
            cyclic.setName("环");
            cyclic.setNext(cyclic);

            var target = new NodeSource();
            BeanUtils.copyProperties(() -> cyclic, () -> target);
            assertEquals("环", target.getName());
            assertSame(cyclic, target.getNext());

            BeanUtils.copyProperties(() -> cyclic, () -> cyclic);
            assertSame(cyclic, cyclic.getNext());
            assertEquals("环", cyclic.getName());

            assertEquals(Set.of(), BeanUtils.getNullPropertyNameSet(() -> cyclic));
            var record = BeanUtils.convertValue(() -> cyclic, NodeRecord.class);
            assertEquals("环", record.name());
            assertSame(cyclic, record.next());
        });
    }

    @Test
    void converterBranchesStillWork() {
        var source = new Source();
        var target = new Target();
        BeanCopier.create(Source.class, Target.class, true).copy(source, target,
                (value, type, _, _) -> switch (type.getName()) {
                    case "int" -> 100;
                    case "long" -> 200L;
                    case "java.util.List" -> List.of();
                    default -> "转换:" + value;
                });
        assertEquals("转换:新值", target.getName());
        assertEquals(100, target.getCount());
        assertEquals("保留", target.getAbsent());
        assertEquals(200L, target.getMismatch());
        assertEquals(List.of(), target.getValues());

        var result = (Result) RecordCopier.create(Source.class, Result.class, true).copy(source,
                (value, type, _, _) -> switch (type.getName()) {
                    case "int" -> 7;
                    case "long" -> 8L;
                    default -> "rec:" + value;
                });
        assertEquals(new Result("rec:新值", 7, "rec:null", 8L, false), result);
    }

    private static SameRecord expectedSameRecord() {
        return new SameRecord(true, (byte) -7, (short) -9, '同', 123, -123456789123456789L, -0.5F, 6.25D,
                true, (byte) 7, (short) 9, '包', 456, 987654321098765432L, 2.5F, -8.75D,
                "same", "42", null, List.of("值"));
    }

    private static int cacheSize(String field) throws ReflectiveOperationException {
        var declared = JvmBeanUtils.class.getDeclaredField(field);
        declared.setAccessible(true);
        return ((Map<?, ?>) declared.get(null)).size();
    }
}
