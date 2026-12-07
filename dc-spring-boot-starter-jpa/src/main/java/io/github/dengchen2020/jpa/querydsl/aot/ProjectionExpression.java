package io.github.dengchen2020.jpa.querydsl.aot;

import com.querydsl.core.types.Expression;
import com.querydsl.core.types.FactoryExpressionBase;
import com.querydsl.core.types.Visitor;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;
import java.util.List;

/**
 * 基于构建期投影工厂的投影表达式。
 *
 * @param <T> 投影类型
 * @author xiaochen
 * @since 2026/12/7
 */
final class ProjectionExpression<T> extends FactoryExpressionBase<T> {

    private final ProjectionCreator<T> creator;

    /**
     * 表达式，构造时已确认全部非空
     */
    private final List<Expression<?>> args;

    /**
     * 表达式位置与投影参数的映射，为 {@code null} 时表示一一对应
     */
    private final int @Nullable [] positions;

    /**
     * 投影参数个数，构造时取一次，避免逐行调用 {@link ProjectionCreator#names()}
     */
    private final int slotCount;

    /**
     * {@link ProjectionCreator#constructors()} 中的下标，只有构造器投影会是非 0
     */
    private final int constructor;

    ProjectionExpression(ProjectionCreator<T> creator, @Nullable Expression<?>[] args, int @Nullable [] positions,
                         int slotCount, int constructor) {
        super(creator.type());
        this.creator = creator;
        this.args = Arrays.asList(args);
        this.positions = positions;
        this.slotCount = slotCount;
        this.constructor = constructor;
    }

    @Override
    public List<Expression<?>> getArgs() {
        return args;
    }

    @Override
    public T newInstance(Object... a) {
        var positions = this.positions;
        if (positions == null) {
            if (a.length != slotCount) {
                throw new IllegalArgumentException("投影参数数量不匹配：" + creator.type().getName());
            }
            return constructor == 0 ? creator.create(a) : creator.create(a, constructor);
        }
        if (a.length != positions.length) {
            throw new IllegalArgumentException("投影参数数量不匹配：" + creator.type().getName());
        }
        var values = new Object[slotCount];
        for (var i = 0; i < positions.length; i++) {
            var position = positions[i];
            if (position >= 0) values[position] = a[i];
        }
        return constructor == 0 ? creator.create(values) : creator.create(values, constructor);
    }

    @Override
    public <R, C> R accept(Visitor<R, C> v, @Nullable C context) {
        return v.visit(this, context);
    }
}
