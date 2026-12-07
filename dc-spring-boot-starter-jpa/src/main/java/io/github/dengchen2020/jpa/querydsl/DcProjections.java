package io.github.dengchen2020.jpa.querydsl;

import com.querydsl.core.types.EntityPath;
import com.querydsl.core.types.Expression;
import com.querydsl.core.types.Projections;
import io.github.dengchen2020.jpa.querydsl.aot.EntityMetaRegistry;
import io.github.dengchen2020.jpa.querydsl.aot.ProjectionCreator;
import io.github.dengchen2020.jpa.querydsl.aot.ProjectionExpressions;
import io.github.dengchen2020.jpa.querydsl.aot.ProjectionRegistry;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.atomic.AtomicReference;

/**
 * 投影查询入口。
 * <p>AOT 构建期生成的注册表安装后走零反射的投影工厂，否则走 {@link QuerydslUtils} 反射实现。</p>
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
public final class DcProjections {

    private static final AtomicReference<@Nullable Registries> registries = new AtomicReference<>();

    private DcProjections() {
    }

    /**
     * 安装构建期生成的注册表，由生成的安装类在 refresh 之前调用，重复安装时以首次为准
     *
     * @param projections 投影工厂注册表
     * @param entityMetas Q 类字段元数据注册表
     */
    static void install(ProjectionRegistry projections, EntityMetaRegistry entityMetas) {
        registries.compareAndSet(null, new Registries(projections, entityMetas));
    }

    /**
     * {@code selectBean} 的投影表达式
     *
     * @param type 投影类型
     * @param path Q 类实例
     * @param exprs 额外字段
     * @param <R> 投影类型
     * @return 投影表达式
     */
    @SuppressWarnings("unchecked")
    public static <R> Expression<R> bean(Class<? extends R> type, EntityPath<?> path, Expression<?>... exprs) {
        var installed = registries.get();
        if (installed == null) return QuerydslUtils.bean(type, path, exprs);
        var plan = installed.projections().plan(type, path.getClass());
        if (plan != null) return ProjectionExpressions.bean(plan, path, exprs);
        var creator = (ProjectionCreator<R>) installed.projections().require(type);
        return ProjectionExpressions.bean(creator, installed.entityMetas().require(path), exprs);
    }

    /**
     * {@code selectRecord} 的投影表达式
     *
     * @param type 投影类型
     * @param path Q 类实例
     * @param exprs 额外字段
     * @param <R> 投影类型
     * @return 投影表达式
     */
    @SuppressWarnings("unchecked")
    public static <R extends Record> Expression<R> record(Class<? extends R> type, EntityPath<?> path, Expression<?>... exprs) {
        var installed = registries.get();
        if (installed == null) return QuerydslUtils.record(type, path, exprs);
        var plan = installed.projections().plan(type, path.getClass());
        if (plan != null) return ProjectionExpressions.record(plan, path, exprs);
        var creator = (ProjectionCreator<R>) installed.projections().require(type);
        return ProjectionExpressions.record(creator, installed.entityMetas().require(path), exprs);
    }

    /**
     * {@code selectConstructor} 的投影表达式
     *
     * @param type 投影类型
     * @param exprs 查询字段
     * @param <R> 投影类型
     * @return 投影表达式
     */
    @SuppressWarnings("unchecked")
    public static <R> Expression<R> constructor(Class<? extends R> type, Expression<?>... exprs) {
        var installed = registries.get();
        if (installed == null) return Projections.constructor(type, exprs);
        var creator = (ProjectionCreator<R>) installed.projections().require(type);
        return ProjectionExpressions.constructor(creator, exprs);
    }

    private record Registries(ProjectionRegistry projections, EntityMetaRegistry entityMetas) {
    }
}
