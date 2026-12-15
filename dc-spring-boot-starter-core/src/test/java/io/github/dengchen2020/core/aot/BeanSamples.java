package io.github.dengchen2020.core.aot;

import java.util.List;

/** 扫描、源码编译与两种运行路径共用的样例。 */
public final class BeanSamples {
    private BeanSamples() {}

    public static class Source {
        public int reads;
        public String getName() { reads++; return "新值"; }
        public Integer getCount() { return 12; }
        public String getAbsent() { return null; }
        public int getMismatch() { return 3; }
        public List<String> getValues() { return List.of("一"); }
    }

    public static class Target {
        public int writes;
        private String name = "旧值";
        private int count = 9;
        private String absent = "保留";
        private long mismatch = 99;
        private List<Integer> values;
        public String getName() { return name; }
        public void setName(String name) { writes++; this.name = name; }
        public int getCount() { return count; }
        public void setCount(int count) { this.count = count; }
        public String getAbsent() { return absent; }
        public void setAbsent(String absent) { this.absent = absent; }
        public long getMismatch() { return mismatch; }
        public void setMismatch(long mismatch) { this.mismatch = mismatch; }
        public List<Integer> getValues() { return values; }
        public void setValues(List<Integer> values) { this.values = values; }
    }

    public static class Child extends Source {}
    public static class ChildTarget extends Target {}
    public record Result(String name, int count, String absent, long mismatch, boolean missing) {}
    public record Empty() {}
    public record PrimitiveSource(boolean bool, byte tiny, short small, char letter, int count, long big, float real, double precise) {}
    public record Boxed(Boolean bool, Byte tiny, Short small, Character letter, Integer count, Long big, Float real, Double precise) {}
    public record Primitives(boolean bool, byte tiny, short small, char letter, int count, long big, float real, double precise) {}
    public static class EmptyBean {}
    public interface Named { String getName(); }
    public interface AlsoNamed { String getName(); }
    public static class Ambiguous implements Named, AlsoNamed {
        public String getName() { return "多接口"; }
    }
    public static class ThrowingSource {
        public int calls;
        public String getName() { calls++; throw new IllegalStateException("getter失败"); }
    }
    public static class CheckedSource {
        public String getName() throws java.io.IOException { throw new java.io.IOException("检查异常"); }
    }
    public static class ThrowingTarget {
        public int calls;
        public void setName(String name) { calls++; throw new IllegalStateException("setter失败"); }
    }
    public record ThrowingRecord(String name) {
        public ThrowingRecord { throw new IllegalStateException("构造器失败"); }
    }
    private static class Hidden {}
    public static Class<?> hiddenType() { return Hidden.class; }
}
