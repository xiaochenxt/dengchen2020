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
    public static class TextSource {
        public int getCount() { return 42; }
        public long getBig() { return 7L; }
        public boolean getActive() { return true; }
        public char getLetter() { return '中'; }
        public Integer getNum() { return 5; }
        public Long getPrice() { return 123456789L; }
        public String getText() { return "文本"; }
    }
    public static class NullNumberSource {
        public Integer getNum() { return null; }
        public Long getPrice() { return null; }
        public String getText() { return "值"; }
    }
    public static class TextTarget {
        private String count = "保留";
        private String big;
        private String active;
        private String letter;
        private String num = "保留";
        private String price = "原价";
        private String text = "旧";
        public String getCount() { return count; }
        public void setCount(String count) { this.count = count; }
        public String getBig() { return big; }
        public void setBig(String big) { this.big = big; }
        public String getActive() { return active; }
        public void setActive(String active) { this.active = active; }
        public String getLetter() { return letter; }
        public void setLetter(String letter) { this.letter = letter; }
        public String getNum() { return num; }
        public void setNum(String num) { this.num = num; }
        public String getPrice() { return price; }
        public void setPrice(String price) { this.price = price; }
        public String getText() { return text; }
        public void setText(String text) { this.text = text; }
    }
    public record TextResult(String count, String big, String active, String letter, String num, String price, String text) {}
    public static class TextBackSource {
        public String getCount() { return "42"; }
        public String getNum() { return "5"; }
        public String getPrice() { return "7"; }
        public String getActive() { return "true"; }
        public String getLetter() { return "中"; }
        public String getRatio() { return "1.5"; }
    }
    public static class TextBackTarget {
        private int count = 3;
        private Integer num = 4;
        private Long price = 5L;
        private boolean active;
        private char letter = '?';
        private double ratio = 9.5;
        public int getCount() { return count; }
        public void setCount(int count) { this.count = count; }
        public Integer getNum() { return num; }
        public void setNum(Integer num) { this.num = num; }
        public Long getPrice() { return price; }
        public void setPrice(Long price) { this.price = price; }
        public boolean isActive() { return active; }
        public void setActive(boolean active) { this.active = active; }
        public char getLetter() { return letter; }
        public void setLetter(char letter) { this.letter = letter; }
        public double getRatio() { return ratio; }
        public void setRatio(double ratio) { this.ratio = ratio; }
    }
    public record TextBackResult(int count, Integer num, Long price, boolean active, char letter, double ratio) {}
    public static class BadTextSource {
        public String getCount() { return "abc"; }
    }
    public record AllTextRecord(String bool, String tiny, String small, String letter, String count, String big, String real, String precise) {}
    public static class AllTextTarget {
        private String bool = "保留";
        private String tiny = "保留";
        private String small = "保留";
        private String letter = "保留";
        private String count = "保留";
        private String big = "保留";
        private String real = "保留";
        private String precise = "保留";
        public String getBool() { return bool; }
        public void setBool(String bool) { this.bool = bool; }
        public String getTiny() { return tiny; }
        public void setTiny(String tiny) { this.tiny = tiny; }
        public String getSmall() { return small; }
        public void setSmall(String small) { this.small = small; }
        public String getLetter() { return letter; }
        public void setLetter(String letter) { this.letter = letter; }
        public String getCount() { return count; }
        public void setCount(String count) { this.count = count; }
        public String getBig() { return big; }
        public void setBig(String big) { this.big = big; }
        public String getReal() { return real; }
        public void setReal(String real) { this.real = real; }
        public String getPrecise() { return precise; }
        public void setPrecise(String precise) { this.precise = precise; }
    }
    public static class AllTextSource {
        public String getBool() { return "true"; }
        public String getTiny() { return "7"; }
        public String getSmall() { return "9"; }
        public String getLetter() { return "中"; }
        public String getCount() { return "42"; }
        public String getBig() { return "123456789123456789"; }
        public String getReal() { return "1.5"; }
        public String getPrecise() { return "3.25"; }
    }
    public static class PrimitiveTarget {
        private boolean bool;
        private byte tiny;
        private short small;
        private char letter = '?';
        private int count;
        private long big;
        private float real;
        private double precise;
        public boolean isBool() { return bool; }
        public void setBool(boolean bool) { this.bool = bool; }
        public byte getTiny() { return tiny; }
        public void setTiny(byte tiny) { this.tiny = tiny; }
        public short getSmall() { return small; }
        public void setSmall(short small) { this.small = small; }
        public char getLetter() { return letter; }
        public void setLetter(char letter) { this.letter = letter; }
        public int getCount() { return count; }
        public void setCount(int count) { this.count = count; }
        public long getBig() { return big; }
        public void setBig(long big) { this.big = big; }
        public float getReal() { return real; }
        public void setReal(float real) { this.real = real; }
        public double getPrecise() { return precise; }
        public void setPrecise(double precise) { this.precise = precise; }
    }
    public static class BoxedTarget {
        private Boolean bool;
        private Byte tiny;
        private Short small;
        private Character letter;
        private Integer count;
        private Long big;
        private Float real;
        private Double precise;
        public Boolean getBool() { return bool; }
        public void setBool(Boolean bool) { this.bool = bool; }
        public Byte getTiny() { return tiny; }
        public void setTiny(Byte tiny) { this.tiny = tiny; }
        public Short getSmall() { return small; }
        public void setSmall(Short small) { this.small = small; }
        public Character getLetter() { return letter; }
        public void setLetter(Character letter) { this.letter = letter; }
        public Integer getCount() { return count; }
        public void setCount(Integer count) { this.count = count; }
        public Long getBig() { return big; }
        public void setBig(Long big) { this.big = big; }
        public Float getReal() { return real; }
        public void setReal(Float real) { this.real = real; }
        public Double getPrecise() { return precise; }
        public void setPrecise(Double precise) { this.precise = precise; }
    }
    public static class EdgeTextSource {
        public String getBool() { return "TRUE"; }
        public String getTiny() { return "-128"; }
        public String getSmall() { return "32767"; }
        public String getLetter() { return "xyz"; }
        public String getCount() { return "-2147483648"; }
        public String getBig() { return "9223372036854775807"; }
        public String getReal() { return "1.5e3"; }
        public String getPrecise() { return "-0.0"; }
    }
    public static class SpecialTextSource {
        public String getBool() { return "abc"; }
        public String getReal() { return "NaN"; }
        public String getPrecise() { return "Infinity"; }
    }
    public static class BadIntSource {
        public String getCount() { return "2147483648"; }
    }
    public static class BadLongSource {
        public String getBig() { return "9223372036854775808"; }
    }
    public static class BadByteSource {
        public String getTiny() { return "128"; }
    }
    public static class BadShortSource {
        public String getSmall() { return "32768"; }
    }
    public static class BadFloatSource {
        public String getReal() { return "1.2.3"; }
    }
    public static class BadDoubleSource {
        public String getPrecise() { return "abc"; }
    }
    public static class EmptyCharSource {
        public String getLetter() { return ""; }
    }
    public static class BooleanTextSource {
        public String getBool() { return "abc"; }
    }
    public static class MultiCharSource {
        public String getLetter() { return "xyz"; }
    }
    public static class NullTextSource {
        public String getBool() { return null; }
        public String getTiny() { return null; }
        public String getSmall() { return null; }
        public String getLetter() { return null; }
        public String getCount() { return null; }
        public String getBig() { return null; }
        public String getReal() { return null; }
        public String getPrecise() { return null; }
    }
    public static class SameSource {
        public boolean isBool() { return true; }
        public byte getTiny() { return -7; }
        public short getSmall() { return -9; }
        public char getLetter() { return '同'; }
        public int getCount() { return 123; }
        public long getBig() { return -123456789123456789L; }
        public float getReal() { return -0.5F; }
        public double getPrecise() { return 6.25D; }
        public Boolean getBoxedBool() { return true; }
        public Byte getBoxedTiny() { return 7; }
        public Short getBoxedSmall() { return 9; }
        public Character getBoxedLetter() { return '包'; }
        public Integer getBoxedCount() { return 456; }
        public Long getBoxedBig() { return 987654321098765432L; }
        public Float getBoxedReal() { return 2.5F; }
        public Double getBoxedPrecise() { return -8.75D; }
        public String getText() { return "same"; }
        public String getNumericText() { return "42"; }
        public String getNullText() { return null; }
        public List<String> getValues() { return List.of("值"); }
        public String getSeq() { return "序列"; }
    }
    public static class SameTarget {
        private boolean bool;
        private byte tiny;
        private short small;
        private char letter = '?';
        private int count;
        private long big;
        private float real;
        private double precise;
        private Boolean boxedBool;
        private Byte boxedTiny;
        private Short boxedSmall;
        private Character boxedLetter;
        private Integer boxedCount;
        private Long boxedBig;
        private Float boxedReal;
        private Double boxedPrecise;
        private String text = "旧";
        private String numericText = "旧";
        private String nullText = "保留";
        private List<String> values;
        public boolean isBool() { return bool; }
        public void setBool(boolean bool) { this.bool = bool; }
        public byte getTiny() { return tiny; }
        public void setTiny(byte tiny) { this.tiny = tiny; }
        public short getSmall() { return small; }
        public void setSmall(short small) { this.small = small; }
        public char getLetter() { return letter; }
        public void setLetter(char letter) { this.letter = letter; }
        public int getCount() { return count; }
        public void setCount(int count) { this.count = count; }
        public long getBig() { return big; }
        public void setBig(long big) { this.big = big; }
        public float getReal() { return real; }
        public void setReal(float real) { this.real = real; }
        public double getPrecise() { return precise; }
        public void setPrecise(double precise) { this.precise = precise; }
        public Boolean getBoxedBool() { return boxedBool; }
        public void setBoxedBool(Boolean boxedBool) { this.boxedBool = boxedBool; }
        public Byte getBoxedTiny() { return boxedTiny; }
        public void setBoxedTiny(Byte boxedTiny) { this.boxedTiny = boxedTiny; }
        public Short getBoxedSmall() { return boxedSmall; }
        public void setBoxedSmall(Short boxedSmall) { this.boxedSmall = boxedSmall; }
        public Character getBoxedLetter() { return boxedLetter; }
        public void setBoxedLetter(Character boxedLetter) { this.boxedLetter = boxedLetter; }
        public Integer getBoxedCount() { return boxedCount; }
        public void setBoxedCount(Integer boxedCount) { this.boxedCount = boxedCount; }
        public Long getBoxedBig() { return boxedBig; }
        public void setBoxedBig(Long boxedBig) { this.boxedBig = boxedBig; }
        public Float getBoxedReal() { return boxedReal; }
        public void setBoxedReal(Float boxedReal) { this.boxedReal = boxedReal; }
        public Double getBoxedPrecise() { return boxedPrecise; }
        public void setBoxedPrecise(Double boxedPrecise) { this.boxedPrecise = boxedPrecise; }
        public String getText() { return text; }
        public void setText(String text) { this.text = text; }
        public String getNumericText() { return numericText; }
        public void setNumericText(String numericText) { this.numericText = numericText; }
        public String getNullText() { return nullText; }
        public void setNullText(String nullText) { this.nullText = nullText; }
        public List<String> getValues() { return values; }
        public void setValues(List<String> values) { this.values = values; }
    }
    public record SameRecord(boolean bool, byte tiny, short small, char letter, int count, long big, float real, double precise,
                             Boolean boxedBool, Byte boxedTiny, Short boxedSmall, Character boxedLetter, Integer boxedCount,
                             Long boxedBig, Float boxedReal, Double boxedPrecise, String text, String numericText,
                             String nullText, List<String> values) {}
    public static class WrapSource {
        public int getCount() { return 7; }
        public Integer getNum() { return 8; }
        public long getBig() { return 9L; }
        public Long getBoxedBig() { return 10L; }
    }
    public static class WrapTarget {
        private Integer count;
        private int num;
        private Long big;
        private long boxedBig;
        public Integer getCount() { return count; }
        public void setCount(Integer count) { this.count = count; }
        public int getNum() { return num; }
        public void setNum(int num) { this.num = num; }
        public Long getBig() { return big; }
        public void setBig(Long big) { this.big = big; }
        public long getBoxedBig() { return boxedBig; }
        public void setBoxedBig(long boxedBig) { this.boxedBig = boxedBig; }
    }
    public static class ObjectTarget {
        private Object text = "保留";
        private CharSequence seq = "保留";
        public Object getText() { return text; }
        public void setText(Object text) { this.text = text; }
        public CharSequence getSeq() { return seq; }
        public void setSeq(CharSequence seq) { this.seq = seq; }
    }
    public static class ObjectSource {
        public Object getText() { return "对象"; }
        public Object getSeq() { return "对象序列"; }
    }
    public static class MixedTextSource {
        public int getCount() { return 42; }
        public String getNumber() { return "5"; }
        public String getText() { return "文本"; }
        public long getBig() { return 7L; }
        public Integer getBoxed() { return 9; }
    }
    public static class MixedTextTarget {
        private String count;
        private int number;
        private String text = "旧";
        private long big;
        private Integer boxed;
        public String getCount() { return count; }
        public void setCount(String count) { this.count = count; }
        public int getNumber() { return number; }
        public void setNumber(int number) { this.number = number; }
        public String getText() { return text; }
        public void setText(String text) { this.text = text; }
        public long getBig() { return big; }
        public void setBig(long big) { this.big = big; }
        public Integer getBoxed() { return boxed; }
        public void setBoxed(Integer boxed) { this.boxed = boxed; }
    }
    public record MixedTextRecord(String count, int number, String text, long big, Integer boxed) {}
    public static class NodeSource {
        private String name;
        private NodeSource next;
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        public NodeSource getNext() { return next; }
        public void setNext(NodeSource next) { this.next = next; }
    }
    public record NodeRecord(String name, NodeSource next) {}
    private static class Hidden {}
    public static Class<?> hiddenType() { return Hidden.class; }
}
