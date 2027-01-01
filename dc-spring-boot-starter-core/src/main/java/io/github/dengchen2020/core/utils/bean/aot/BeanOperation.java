package io.github.dengchen2020.core.utils.bean.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.Set;

/**
 * 构建期生成的 Bean 操作契约，运行期不依赖属性反射。
 */
@NullMarked
public interface BeanOperation {

    enum Kind { COPY, RECORD, NULL_PROPERTIES }

    Kind kind();

    Class<?> sourceType();

    /** 空属性查询使用 Object.class。 */
    Class<?> targetType();

    /** copy 返回目标实例，Record 转换返回新实例，空属性查询返回可变 Set。 */
    Object apply(Object source, @Nullable Object target, Set<String> ignored);
}
