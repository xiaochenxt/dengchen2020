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
