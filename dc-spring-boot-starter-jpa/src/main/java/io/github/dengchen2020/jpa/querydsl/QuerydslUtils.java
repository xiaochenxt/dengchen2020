package io.github.dengchen2020.jpa.querydsl;

import com.querydsl.core.types.*;
import org.jspecify.annotations.NullMarked;
import org.springframework.cglib.core.ReflectUtils;
import org.springframework.util.ConcurrentReferenceHashMap;
import org.springframework.util.ReflectionUtils;

import java.beans.PropertyDescriptor;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentMap;

import static io.github.dengchen2020.jpa.querydsl.QuerydslConstants.EMPTY_EXPRESSIONS;

/**
 * Querydsl工具类
 * @author xiaochen
 * @since 2025/11/24
 */
@NullMarked
public final class QuerydslUtils {

    private QuerydslUtils() {}

    private record BeanCacheKey(EntityPath<?> entity, Class<?> type) {}
    private record RecordCacheKey(EntityPath<?> entity, Class<?> type, boolean missingFieldToNull) {}

    private static final ConcurrentMap<BeanCacheKey, Expression<?>[]> beansExpressionCache = new ConcurrentReferenceHashMap<>();
    private static final ConcurrentMap<RecordCacheKey, Expression<?>[]> recordExpressionCache = new ConcurrentReferenceHashMap<>();

    /**
     * 为给定类型和Q类创建setter调用投影所需的表达式
     * @param type 投影类型
     * @param entity Q类实例
     * @return 表达式数组
     */
    private static <T> Expression<?>[] generateSetterExpressions(
            Class<? extends T> type, EntityPath<?> entity) {
        var cacheKey = new BeanCacheKey(entity, type);
        var cache = beansExpressionCache.get(cacheKey);
        if (cache != null) return cache;

        var entityFieldMap = getEntityFieldMap(entity);
        List<Expression<?>> expressions = new ArrayList<>();
        var propertyDescriptor = ReflectUtils.getBeanSetters(type);
        for (PropertyDescriptor descriptor : propertyDescriptor) {
            Expression<?> expression = entityFieldMap.get(descriptor.getName());
            if (expression != null) expressions.add(expression);
        }

        var expressionsArray = expressions.isEmpty() ? EMPTY_EXPRESSIONS : expressions.toArray(EMPTY_EXPRESSIONS);
        beansExpressionCache.put(cacheKey, expressionsArray);
        return expressionsArray;
    }

    /**
     * 为给定Record类型和Q类创建构造调用投影所需的表达式
     *
     * @param type 投影类型
     * @param entity  Q类实例
     * @return 表达式数组
     */
    private static <T extends Record> Expression<?>[] generateRecordConstructorExpressions(
            Class<T> type, EntityPath<?> entity, boolean missingFieldToNull) {
        var cacheKey = new RecordCacheKey(entity, type, missingFieldToNull);
        var cache = recordExpressionCache.get(cacheKey);
        if (cache != null) return cache;

        var entityFieldMap = getEntityFieldMap(entity);
        RecordComponent[] recordComponents = type.getRecordComponents();
        List<Expression<?>> expressions = new ArrayList<>(recordComponents.length);

        for (RecordComponent recordComponent : recordComponents) {
            Expression<?> expression = entityFieldMap.get(recordComponent.getName());
            if (expression != null) {
                expressions.add(expression);
            } else {
                if (missingFieldToNull) {
                    expressions.add(QuerydslConstants.nullExpression(recordComponent.getType()));
                }
            }
        }

        var expressionsArray = expressions.isEmpty() ? EMPTY_EXPRESSIONS : expressions.toArray(EMPTY_EXPRESSIONS);
        recordExpressionCache.put(cacheKey, expressionsArray);
        return expressionsArray;
    }

    private static Map<String, Expression<?>> getEntityFieldMap(EntityPath<?> entityPath) {
        Map<String, Expression<?>> fieldMap = new HashMap<>();
        ReflectionUtils.doWithLocalFields(entityPath.getClass(), field -> {
            if (Expression.class.isAssignableFrom(field.getType())) {
                try {
                    fieldMap.put(field.getName(), (Expression<?>) field.get(entityPath));
                } catch (IllegalAccessException ignored) {}
            }
        });
        return fieldMap;
    }

    public static void clearCache() {
        beansExpressionCache.clear();
        recordExpressionCache.clear();
    }

    @SuppressWarnings("unchecked")
    static <T> FactoryExpression<T> bean(Class<? extends T> type, EntityPath<?> entityPath, Expression<?>... exprs) {
        if (type.isRecord()) return (FactoryExpression<T>) record((Class<? extends Record>) type, entityPath, exprs);
        var setters = generateSetterExpressions(type, entityPath);
        if (exprs.length == 0) return Projections.bean(type, setters);
        if (setters.length == 0) return Projections.bean(type, exprs);
        var expressions = new Expression<?>[setters.length + exprs.length];
        System.arraycopy(setters, 0, expressions, 0, setters.length);
        System.arraycopy(exprs, 0, expressions, setters.length, exprs.length);
        return Projections.bean(type, expressions);
    }

    static <T extends Record> ConstructorExpression<T> record(
            Class<? extends T> type, EntityPath<?> entityPath, Expression<?>... exprs) {
        if (exprs.length == 0) {
            var components = generateRecordConstructorExpressions(type, entityPath, true);
            return Projections.constructor(type, components);
        }
        var components = generateRecordConstructorExpressions(type, entityPath, false);
        if (components.length == 0) return Projections.constructor(type, exprs);
        var expressions = new Expression<?>[components.length + exprs.length];
        System.arraycopy(components, 0, expressions, 0, components.length);
        System.arraycopy(exprs, 0, expressions, components.length, exprs.length);
        return Projections.constructor(type, expressions);
    }

}
