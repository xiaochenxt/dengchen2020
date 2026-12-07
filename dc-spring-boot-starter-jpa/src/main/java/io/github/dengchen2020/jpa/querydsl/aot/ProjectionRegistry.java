package io.github.dengchen2020.jpa.querydsl.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * 构建期生成的投影工厂注册表。
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
public interface ProjectionRegistry {

    /**
     * 查找投影工厂
     *
     * @param type 投影类型
     * @return 投影工厂，构建期未生成时返回 {@code null}
     */
    @Nullable ProjectionCreator<?> creator(Class<?> type);

    /**
     * 查找投影与 Q 类的匹配结果
     *
     * @param type 投影类型
     * @param pathType Q 类类型
     * @return 匹配结果，构建期未生成时返回 {@code null}
     */
    @Nullable ProjectionPlan plan(Class<?> type, Class<?> pathType);

    /**
     * 获取投影工厂，未生成时抛出异常
     *
     * @param type 投影类型
     * @return 投影工厂
     */
    default ProjectionCreator<?> require(Class<?> type) {
        var creator = creator(type);
        if (creator != null) return creator;
        throw new IllegalArgumentException("构建期未发现投影类型：" + type.getName()
                + "，selectBean/selectRecord/selectConstructor 必须以类字面量方式调用");
    }
}
