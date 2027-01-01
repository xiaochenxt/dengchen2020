package io.github.dengchen2020.jpa.querydsl;

import com.querydsl.core.types.Expression;
import com.querydsl.core.types.NullExpression;
import com.querydsl.core.types.Predicate;
import com.querydsl.core.types.dsl.Expressions;
import com.querydsl.core.util.PrimitiveUtils;
import org.jspecify.annotations.NullMarked;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Map;

/**
 * Querydsl 常用空值表达式常量
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
public final class QuerydslConstants {

    public static final Predicate[] EMPTY_PREDICATE = new Predicate[0];
    public static final Expression<?>[] EMPTY_EXPRESSIONS = new Expression[0];

    public static final NullExpression<String> NULL_STRING = Expressions.nullExpression(String.class);
    public static final NullExpression<Long> NULL_LONG = Expressions.nullExpression(Long.class);
    public static final NullExpression<Integer> NULL_INTEGER = Expressions.nullExpression(Integer.class);
    public static final NullExpression<Boolean> NULL_BOOLEAN = Expressions.nullExpression(Boolean.class);
    public static final NullExpression<Double> NULL_DOUBLE = Expressions.nullExpression(Double.class);
    public static final NullExpression<Float> NULL_FLOAT = Expressions.nullExpression(Float.class);
    public static final NullExpression<Short> NULL_SHORT = Expressions.nullExpression(Short.class);
    public static final NullExpression<Byte> NULL_BYTE = Expressions.nullExpression(Byte.class);
    public static final NullExpression<Character> NULL_CHARACTER = Expressions.nullExpression(Character.class);
    public static final NullExpression<Long> NULL_LONG_PRIMITIVE = Expressions.nullExpression(Long.TYPE);
    public static final NullExpression<Integer> NULL_INTEGER_PRIMITIVE = Expressions.nullExpression(Integer.TYPE);
    public static final NullExpression<Boolean> NULL_BOOLEAN_PRIMITIVE = Expressions.nullExpression(Boolean.TYPE);
    public static final NullExpression<Double> NULL_DOUBLE_PRIMITIVE = Expressions.nullExpression(Double.TYPE);
    public static final NullExpression<Float> NULL_FLOAT_PRIMITIVE = Expressions.nullExpression(Float.TYPE);
    public static final NullExpression<Short> NULL_SHORT_PRIMITIVE = Expressions.nullExpression(Short.TYPE);
    public static final NullExpression<Byte> NULL_BYTE_PRIMITIVE = Expressions.nullExpression(Byte.TYPE);
    public static final NullExpression<Character> NULL_CHARACTER_PRIMITIVE = Expressions.nullExpression(Character.TYPE);
    public static final NullExpression<BigDecimal> NULL_BIG_DECIMAL = Expressions.nullExpression(BigDecimal.class);
    public static final NullExpression<BigInteger> NULL_BIG_INTEGER = Expressions.nullExpression(BigInteger.class);

    /**
     * 基本类型与包装类型对应的空值表达式
     */
    public static final Map<Class<?>, NullExpression<?>> PRIMITIVES_NULL_EXPRESSIONS = Map.ofEntries(
            Map.entry(Long.class, NULL_LONG),
            Map.entry(Integer.class, NULL_INTEGER),
            Map.entry(Boolean.class, NULL_BOOLEAN),
            Map.entry(Double.class, NULL_DOUBLE),
            Map.entry(Float.class, NULL_FLOAT),
            Map.entry(Byte.class, NULL_BYTE),
            Map.entry(Short.class, NULL_SHORT),
            Map.entry(Character.class, NULL_CHARACTER),
            Map.entry(Long.TYPE, NULL_LONG_PRIMITIVE),
            Map.entry(Integer.TYPE, NULL_INTEGER_PRIMITIVE),
            Map.entry(Boolean.TYPE, NULL_BOOLEAN_PRIMITIVE),
            Map.entry(Double.TYPE, NULL_DOUBLE_PRIMITIVE),
            Map.entry(Float.TYPE, NULL_FLOAT_PRIMITIVE),
            Map.entry(Byte.TYPE, NULL_BYTE_PRIMITIVE),
            Map.entry(Short.TYPE, NULL_SHORT_PRIMITIVE),
            Map.entry(Character.TYPE, NULL_CHARACTER_PRIMITIVE));

    /**
     * 空值表达式
     * <p>String、基本类型与包装类型、BigDecimal、BigInteger 用共享常量，Object 用默认实例，其余按类型创建</p>
     *
     * @param type 字段类型
     * @return 空值表达式
     */
    public static Expression<?> nullExpression(Class<?> type) {
        if (type == String.class) return NULL_STRING;
        if (type.isPrimitive() || PrimitiveUtils.isWrapperType(type)) return PRIMITIVES_NULL_EXPRESSIONS.get(type);
        if (type == BigDecimal.class) return NULL_BIG_DECIMAL;
        if (type == BigInteger.class) return NULL_BIG_INTEGER;
        if (type == Object.class) return Expressions.nullExpression();
        return Expressions.nullExpression(type);
    }

    private QuerydslConstants() {
    }
}
