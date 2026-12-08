package io.github.dengchen2020.core.utils.bean.aot;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.Map;

/**
 * 生成操作的注册表，只按操作种类、源类型和目标类型精确查表，不匹配父类或接口。
 * 未命中返回 null，由入口根据 native-image 边界决定是否允许 JVM 兜底。
 */
@NullMarked
public final class BeanOperationsRegistry {

    private final Map<BeanOperation.Kind, Map<Class<?>, Map<Class<?>, BeanOperation>>> exact =
            new EnumMap<>(BeanOperation.Kind.class);

    public BeanOperationsRegistry(BeanOperation... operations) {
        for (var operation : operations) {
            exact.computeIfAbsent(operation.kind(), _ -> new HashMap<>())
                    .computeIfAbsent(operation.sourceType(), _ -> new HashMap<>())
                    .put(operation.targetType(), operation);
        }
    }

    public @Nullable BeanOperation find(BeanOperation.Kind kind, Class<?> source, Class<?> target) {
        var bySource = exact.get(kind);
        if (bySource == null) return null;
        var byTarget = bySource.get(source);
        return byTarget == null ? null : byTarget.get(target);
    }
}
