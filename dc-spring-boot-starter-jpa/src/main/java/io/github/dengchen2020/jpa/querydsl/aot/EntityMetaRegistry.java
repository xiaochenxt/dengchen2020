package io.github.dengchen2020.jpa.querydsl.aot;

import com.querydsl.core.types.EntityPath;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

/**
 * 构建期生成的 Q 类字段元数据注册表。
 *
 * @author xiaochen
 * @since 2026/12/7
 */
@NullMarked
public interface EntityMetaRegistry {

    /**
     * 查找 Q 类字段元数据
     *
     * @param path Q 类实例
     * @return 字段元数据，构建期未生成时返回 {@code null}
     */
    @Nullable EntityMeta meta(EntityPath<?> path);

    /**
     * 获取 Q 类字段元数据，未生成时抛出异常
     *
     * @param path Q 类实例
     * @return 字段元数据
     */
    default EntityMeta require(EntityPath<?> path) {
        var meta = meta(path);
        if (meta != null) return meta;
        throw new IllegalStateException("构建期未生成 Q 类字段元数据：" + path.getClass().getName()
                + "，请确认该 Q 类所在包在启动类包路径下，或实体所在依赖可被解析");
    }
}
