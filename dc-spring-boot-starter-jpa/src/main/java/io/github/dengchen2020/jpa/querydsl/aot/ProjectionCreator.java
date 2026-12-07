package io.github.dengchen2020.jpa.querydsl.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * 投影工厂，以直接调用构造器或 setter 的方式装配投影对象，运行期不使用反射。
 * <p>AOT 构建期会为每个投影类型生成一个实现（{@code Xxx_DcCreator}）。</p>
 *
 * @param <T> 投影类型
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
public interface ProjectionCreator<T> {

    /**
     * 投影类型
     *
     * @return 投影类型
     */
    Class<T> type();

    /**
     * 投影参数名称
     * <p>顺序与 {@link #types()}、{@link #create(Object[])} 一致，用于与实体 QueryDSL 字段匹配；返回的是共享只读数组，调用方不得修改</p>
     *
     * @return 参数名称
     */
    String[] names();

    /**
     * 投影参数类型
     * <p>顺序与 {@link #names()} 一致，用于补齐实体中缺失的投影字段；返回的是共享只读数组，调用方不得修改</p>
     *
     * @return 参数类型
     */
    Class<?>[] types();

    /**
     * 是否为 record 投影
     * <p>record 投影通过构造器装配，缺失字段以空值表达式补齐；JavaBean 投影通过 setter 装配，缺失字段保持不变</p>
     *
     * @return record 投影返回 {@code true}
     */
    boolean isRecord();

    /**
     * 使用参数值创建投影对象
     *
     * @param values 参数值，顺序与 {@link #names()} 一致；JavaBean 投影未匹配的参数为 {@code null}
     * @return 投影对象
     */
    T create(@Nullable Object[] values);

    /**
     * 可用构造器的参数类型，每个元素是一个构造器的参数类型数组
     * <p>只有构造器投影会生成多个，其余默认只有与 {@link #types()} 一致的单个构造器</p>
     *
     * @return 构造器参数类型
     */
    default Class<?>[][] constructors() {
        return new Class<?>[][]{types()};
    }

    /**
     * 按指定构造器创建投影对象
     *
     * @param values 参数值，顺序与该构造器的参数一致
     * @param constructor {@link #constructors()} 中的下标
     * @return 投影对象
     */
    default T create(@Nullable Object[] values, int constructor) {
        return create(values);
    }
}
