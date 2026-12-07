package io.github.dengchen2020.jpa.querydsl.aot;

import com.querydsl.core.types.EntityPath;
import com.querydsl.core.types.Expression;
import org.jspecify.annotations.NullMarked;

/**
 * 构建期生成的投影与实体字段匹配结果。
 * <p>投影参数名与 Q 类字段名都在构建期已知，匹配结果直接生成为读取 Q 类字段的代码，运行期不再按名查 Map。</p>
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
public interface ProjectionPlan {

    /**
     * 投影工厂
     *
     * @return 投影工厂
     */
    ProjectionCreator<?> creator();

    /**
     * 实体字段表达式，顺序与 {@link ProjectionCreator#names()} 一致，未匹配实体字段的为 {@code null}
     *
     * @param path Q 类实例
     * @return 实体字段表达式数组，每次调用返回新数组
     */
    Expression<?>[] slots(EntityPath<?> path);
}
