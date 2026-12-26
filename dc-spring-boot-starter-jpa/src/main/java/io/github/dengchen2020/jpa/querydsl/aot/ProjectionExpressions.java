package io.github.dengchen2020.jpa.querydsl.aot;

import com.querydsl.core.types.*;
import com.querydsl.core.util.PrimitiveUtils;
import io.github.dengchen2020.jpa.querydsl.QuerydslConstants;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Arrays;

/**
 * dc QueryDSL 投影表达式构建。
 * <p>投影字段匹配优先用构建期生成的 {@link ProjectionPlan}（直接读 Q 类字段），未生成时按名匹配
 * {@link EntityMeta}；对象装配依据构建期生成的 {@link ProjectionCreator}，运行期不使用反射。</p>
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
public final class ProjectionExpressions {

    private static final boolean[] NO_EXTRA = new boolean[0];

    private static final Expression<?>[] NO_ARGS = new Expression<?>[0];

    private static final int[] NO_POSITIONS = new int[0];

    private ProjectionExpressions() {
    }

    /**
     * 创建 JavaBean 投影
     * <p>按投影属性名匹配实体字段，额外表达式同样按名称绑定；属性名不存在的表达式不绑定任何属性，
     * 但仍进 select，值丢弃，未匹配的属性保持默认值，与 {@code QBean} 的行为一致</p>
     *
     * @param plan 投影与实体字段的匹配结果
     * @param path Q 类实例
     * @param extra 额外投影表达式
     * @param <T> 投影类型
     * @return 投影表达式
     */
    @SuppressWarnings("unchecked")
    public static <T> FactoryExpression<T> bean(ProjectionPlan plan, EntityPath<?> path, Expression<?>... extra) {
        return projection((ProjectionCreator<T>) plan.creator(), plan.slots(path), extra, false);
    }

    /**
     * 创建 record 投影
     * <p>按 record 组件名匹配实体字段，未匹配的组件由额外表达式补齐；未提供额外表达式时以空值表达式补齐</p>
     *
     * @param plan 投影与实体字段的匹配结果
     * @param path Q 类实例
     * @param extra 额外投影表达式
     * @param <T> 投影类型
     * @return 投影表达式
     */
    @SuppressWarnings("unchecked")
    public static <T> FactoryExpression<T> record(ProjectionPlan plan, EntityPath<?> path, Expression<?>... extra) {
        return projection((ProjectionCreator<T>) plan.creator(), plan.slots(path), extra, extra.length == 0);
    }

    /**
     * 创建 JavaBean 投影，按名匹配实体字段
     *
     * @param creator JavaBean 投影工厂
     * @param meta 实体字段元数据
     * @param extra 额外投影表达式
     * @param <T> 投影类型
     * @return 投影表达式
     */
    public static <T> FactoryExpression<T> bean(ProjectionCreator<T> creator, EntityMeta meta, Expression<?>... extra) {
        return projection(creator, slots(creator, meta), extra, false);
    }

    /**
     * 创建 record 投影，按名匹配实体字段
     *
     * @param creator record 投影工厂
     * @param meta 实体字段元数据
     * @param extra 额外投影表达式
     * @param <T> 投影类型
     * @return 投影表达式
     */
    public static <T> FactoryExpression<T> record(ProjectionCreator<T> creator, EntityMeta meta, Expression<?>... extra) {
        return projection(creator, slots(creator, meta), extra, extra.length == 0);
    }

    /**
     * 创建构造器投影
     * <p>按表达式的个数、类型与顺序匹配构造器，与 {@code ConstructorExpression} 的构造器解析规则一致</p>
     *
     * @param creator 投影工厂
     * @param exprs 投影表达式
     * @param <T> 投影类型
     * @return 投影表达式
     */
    public static <T> FactoryExpression<T> constructor(ProjectionCreator<T> creator, Expression<?>... exprs) {
        var constructors = creator.constructors();
        for (var i = 0; i < constructors.length; i++) {
            if (matches(constructors[i], exprs)) {
                return new ProjectionExpression<>(creator, exprs, null, exprs.length, i);
            }
        }
        var types = new String[exprs.length];
        for (var i = 0; i < exprs.length; i++) types[i] = exprs[i].getType().getName();
        throw new IllegalArgumentException("没有匹配的构造器：" + creator.type().getName() + "，表达式类型：" + Arrays.toString(types));
    }

    private static boolean matches(Class<?>[] parameters, Expression<?>[] exprs) {
        if (parameters.length != exprs.length) return false;
        for (var i = 0; i < parameters.length; i++) {
            if (!normalize(parameters[i]).isAssignableFrom(normalize(exprs[i].getType()))) return false;
        }
        return true;
    }

    private static Class<?> normalize(Class<?> type) {
        var component = type.isArray() ? type.getComponentType() : type;
        return PrimitiveUtils.wrap(component);
    }

    private static <T> FactoryExpression<T> projection(ProjectionCreator<T> creator, @Nullable Expression<?>[] slots,
                                                       Expression<?>[] extra, boolean fillNull) {
        var names = creator.names();
        var types = creator.types();
        if (types.length != names.length || slots.length != names.length) {
            throw new IllegalArgumentException("投影工厂参数定义不一致：" + creator.type().getName());
        }
        if (extra.length == 0 && filled(slots)) {
            return new ProjectionExpression<>(creator, slots, null, names.length, 0);
        }
        var used = extra.length == 0 ? NO_EXTRA : new boolean[extra.length];
        if (creator.isRecord()) {
            var next = 0;
            for (var i = 0; i < names.length; i++) {
                if (slots[i] != null) continue;
                while (next < extra.length && used[next]) next++;
                if (next < extra.length) {
                    slots[i] = extra[next];
                    used[next] = true;
                } else if (fillNull) {
                    slots[i] = QuerydslConstants.nullExpression(types[i]);
                } else {
                    throw new IllegalArgumentException("投影组件缺少表达式：" + creator.type().getName() + "." + names[i]);
                }
            }
            for (var i = 0; i < extra.length; i++) {
                if (!used[i]) {
                    throw new IllegalArgumentException("多余的投影表达式：" + extra[i] + "，投影类型：" + creator.type().getName());
                }
            }
        } else {
            // 与 QBean 一致：只按属性名绑定；属性名不存在的表达式不绑定任何属性，但仍进 select，值丢弃
            bindByName(names, slots, extra, used);
        }
        var size = 0;
        for (var slot : slots) if (slot != null) size++;
        var unused = 0;
        for (var i = 0; i < extra.length; i++) if (!used[i]) unused++;
        if (size == names.length && unused == 0) return new ProjectionExpression<>(creator, slots, null, names.length, 0);
        if (size == 0 && unused == 0) return new ProjectionExpression<>(creator, NO_ARGS, NO_POSITIONS, names.length, 0);
        var args = new Expression<?>[size + unused];
        var positions = new int[size + unused];
        var index = 0;
        for (var i = 0; i < names.length; i++) {
            var slot = slots[i];
            if (slot == null) continue;
            args[index] = slot;
            positions[index++] = i;
        }
        for (var i = 0; i < extra.length; i++) {
            if (used[i]) continue;
            args[index] = extra[i];
            positions[index++] = -1;
        }
        return new ProjectionExpression<>(creator, args, positions, names.length, 0);
    }

    private static boolean filled(@Nullable Expression<?>[] slots) {
        for (var slot : slots) if (slot == null) return false;
        return true;
    }

    private static @Nullable Expression<?>[] slots(ProjectionCreator<?> creator, EntityMeta meta) {
        var names = creator.names();
        var slots = new @Nullable Expression<?>[names.length];
        for (var i = 0; i < names.length; i++) slots[i] = meta.field(names[i]);
        return slots;
    }

    private static void bindByName(String[] names, @Nullable Expression<?>[] slots,
                                   Expression<?>[] extra, boolean[] used) {
        for (var i = 0; i < extra.length; i++) {
            var name = pathName(extra[i]);
            if (name == null) continue;
            for (var j = 0; j < names.length; j++) {
                if (name.equals(names[j])) {
                    slots[j] = extra[i];
                    used[i] = true;
                    break;
                }
            }
        }
    }

    private static @Nullable String pathName(Expression<?> expression) {
        if (expression instanceof Path<?> path) return path.getMetadata().getName();
        if (expression instanceof Operation<?> operation && operation.getOperator() == Ops.ALIAS
                && operation.getArg(1) instanceof Path<?> path) return path.getMetadata().getName();
        return null;
    }
}
