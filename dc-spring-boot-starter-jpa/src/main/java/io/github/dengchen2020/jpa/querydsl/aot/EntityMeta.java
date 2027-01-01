package io.github.dengchen2020.jpa.querydsl.aot;

import com.querydsl.core.types.Expression;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * Q 类字段元数据，运行期不反射。
 * <p>AOT 构建期为每个 Q 类生成一个实现（{@code QXxx_DcMeta}），以直接读取字段的方式按名查找表达式。</p>
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
public interface EntityMeta {

    /**
     * 按字段名查找 Q 类中的字段表达式
     * <p>包含 Q 类及其父类中所有 QueryDSL 表达式字段，子类同名字段优先</p>
     *
     * @param name 字段名
     * @return 字段表达式，Q 类中没有该字段时返回 {@code null}
     */
    @Nullable Expression<?> field(String name);
}
