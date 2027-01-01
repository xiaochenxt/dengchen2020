package io.github.dengchen2020.core.utils.bean;

import io.github.dengchen2020.core.utils.bean.aot.BeanOperation;
import io.github.dengchen2020.core.utils.bean.aot.BeanOperationsRegistry;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.springframework.core.NativeDetector;

import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static io.github.dengchen2020.core.utils.EmptyConstant.EMPTY_STRING_ARRAY;

/**
 * 忽略 null 的 Bean 操作入口，优先使用 process-aot 生成的直接调用代码。
 * <p>调用处使用直接 lambda／方法引用，Record 目标使用类字面量，以便构建期识别类型。
 * Supplier 按参数顺序各求值一次。生成操作未安装或缺失时，仅非 native-image
 * 可以回退到已有 JVM 实现；启用 Spring AOT 的 JVM 同样允许回退。</p>
 * <p>AOT 操作仅按对象实际类型精确查表，不做父类、接口或代理的兼容匹配。
 * 源对象和目标对象均应使用实际类型接收，确保 lambda 的静态返回类型与对象的实际类型一致；
 * 不要用父类或接口变量接收子类对象。推荐 {@code var source = new Source();}。
 * {@code var} 仅推断初始化表达式的静态类型，接收返回父类的方法结果时仍是父类类型；
 * 方法参数、返回值及方法引用也应使用实际类型。</p>
 * <p>生成代码每个 getter 读取一次，JVM 原实现可能读取两次，getter 应保持稳定。</p>
 * <pre>{@code
 * var source = new Source();
 * var target = new Target();
 * BeanUtils.copyProperties(() -> source, () -> target, "id");
 * var record = BeanUtils.convertValue(() -> source, TargetRecord.class);
 * }</pre>
 * @author xiaochen
 * @since 2025/1/6
 */
@NullMarked
public final class BeanUtils {

    private static final AtomicReference<@Nullable BeanOperationsRegistry> REGISTRY = new AtomicReference<>();

    private BeanUtils() {}

    /** 由生成的同包 installer 在 Spring refresh 前安装，重复安装以首次为准。 */
    static void install(BeanOperationsRegistry registry) {
        REGISTRY.compareAndSet(null, registry);
    }

    /**
     * 复制兼容的同名属性（可赋值类型、基本类型与对应包装类互转、基本类型与包装类同 String 互转，
     * String 转数字/布尔/字符按 JDK 解析规则，格式非法时运行期抛异常），源值为 null 时保留目标原值；目标不能是 Record。
     * @param source 源对象，使用实际类型接收，推荐 {@code var source = new Source();}
     * @param target 目标对象，使用实际类型接收；两个 Supplier 的静态返回类型均须与实际类型一致
     */
    public static <S, T> void copyProperties(Supplier<? extends S> source, Supplier<? extends T> target) {
        copyProperties(source, target, Set.of());
    }

    /** 被忽略属性不调用 getter/setter，其余规则同 {@link #copyProperties(Supplier, Supplier)}。 */
    public static <S, T> void copyProperties(Supplier<? extends S> source, Supplier<? extends T> target,
                                            String... ignoreProperties) {
        copyProperties(source, target, Set.of(ignoreProperties));
    }

    /**
     * 被忽略属性不调用 getter/setter，保留目标原值。
     * 源、目标均须使用实际类型接收，类型约定同 {@link #copyProperties(Supplier, Supplier)}。
     */
    public static <S, T> void copyProperties(Supplier<? extends S> source, Supplier<? extends T> target,
                                            Set<String> ignoreProperties) {
        var from = source.get();
        var to = target.get();
        var operation = find(BeanOperation.Kind.COPY, from.getClass(), to.getClass());
        if (operation != null) {
            operation.apply(from, to, ignoreProperties);
            return;
        }
        if (NativeDetector.inNativeImage()) throw unavailable(BeanOperation.Kind.COPY, from.getClass(), to.getClass());
        JvmBeanUtils.copy(from, to, ignoreProperties);
    }

    /**
     * 新建 Record，缺失、不兼容、null 组件使用零值；类型兼容包括对应的装拆箱及基本类型与包装类同 String 互转
     * （String 转数字/布尔/字符按 JDK 解析规则，格式非法时运行期抛异常），不含数字拓宽。
     * @param source 源对象，使用实际类型接收，Supplier 的静态返回类型须与实际类型一致；推荐 {@code var source = new Source();}
     * @param targetClass 目标 Record 的类字面量
     */
    public static <S, T extends Record> T convertValue(Supplier<? extends S> source, Class<T> targetClass) {
        return convertValue(source, targetClass, Set.of());
    }

    /** 被忽略的 Record 组件使用零值，源对象的实际类型约定同 {@link #convertValue(Supplier, Class)}。 */
    public static <S, T extends Record> T convertValue(Supplier<? extends S> source, Class<T> targetClass,
                                                       String... ignoreProperties) {
        return convertValue(source, targetClass, Set.of(ignoreProperties));
    }

    /** 被忽略组件不读取源属性，直接使用零值，源对象的实际类型约定同 {@link #convertValue(Supplier, Class)}。 */
    @SuppressWarnings("unchecked")
    public static <S, T extends Record> T convertValue(Supplier<? extends S> source, Class<T> targetClass,
                                                       Set<String> ignoreProperties) {
        var from = source.get();
        var operation = find(BeanOperation.Kind.RECORD, from.getClass(), targetClass);
        if (operation != null) return (T) operation.apply(from, null, ignoreProperties);
        if (NativeDetector.inNativeImage()) throw unavailable(BeanOperation.Kind.RECORD, from.getClass(), targetClass);
        return JvmBeanUtils.convert(from, targetClass, ignoreProperties);
    }

    /** 查询值为 null 的可读属性名，包含 Record 组件，实际类型约定同 {@link #getNullPropertyNameSet(Supplier)}。 */
    public static <S> String[] getNullPropertyNames(Supplier<? extends S> source) {
        return getNullPropertyNameSet(source).toArray(EMPTY_STRING_ARRAY);
    }

    /**
     * 查询值为 null 的可读属性名，返回可修改集合。
     * @param source 源对象，使用实际类型接收，Supplier 的静态返回类型须与实际类型一致；推荐 {@code var source = new Source();}
     */
    @SuppressWarnings("unchecked")
    public static <S> Set<String> getNullPropertyNameSet(Supplier<? extends S> source) {
        var from = source.get();
        var operation = find(BeanOperation.Kind.NULL_PROPERTIES, from.getClass(), Object.class);
        if (operation != null) return (Set<String>) operation.apply(from, null, Set.of());
        if (NativeDetector.inNativeImage()) throw unavailable(BeanOperation.Kind.NULL_PROPERTIES, from.getClass(), Object.class);
        return JvmBeanUtils.nullProperties(from);
    }

    private static @Nullable BeanOperation find(BeanOperation.Kind kind, Class<?> source, Class<?> target) {
        var registry = REGISTRY.get();
        return registry == null ? null : registry.find(kind, source, target);
    }

    private static IllegalStateException unavailable(BeanOperation.Kind kind, Class<?> source, Class<?> target) {
        return new IllegalStateException("native-image 缺少精确类型的 Bean AOT 操作或注册表尚未安装："
                + kind + " / " + source.getName() + " -> " + target.getName());
    }
}
