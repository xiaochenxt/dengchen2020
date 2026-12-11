package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.Collection;
import java.util.List;

/**
 * 内置策略：未使用 {@code @Lock} 注解且未引用 {@code DLock} / {@code RedissonLock} 时，排除 dc-lock 的自动配置。
 * <p>{@code LockAutoConfiguration} 会创建 Redisson 客户端并注册匹配 {@code @Lock} 方法的切面；
 * 判定依据是用户包（含同包名的业务二方库）字节码。用户包为空时不做任何判定。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
public final class UnusedLockAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    private static final List<String> LOCK_ANNOTATIONS = List.of(
            "io.github.dengchen2020.lock.annotation.Lock");

    private static final List<String> LOCK_TYPES = List.of(
            "io.github.dengchen2020.lock.api.DLock",
            "io.github.dengchen2020.lock.api.RedissonLock");

    private static final String AUTO_CONFIGURATION = "io.github.dengchen2020.lock.config.LockAutoConfiguration";

    private static final List<String> PROVIDED_TYPES = List.of(
            "io.github.dengchen2020.lock.api.RedissonLock",
            "io.github.dengchen2020.lock.LockAop");

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        if (context.basePackages().isEmpty()) return List.of();
        if (context.isAnyAnnotationUsed(LOCK_ANNOTATIONS)) return List.of();
        if (context.isAnyTypeReferenced(LOCK_TYPES)) return List.of();
        if (!context.isPresent(AUTO_CONFIGURATION)) return List.of();
        return List.of(new AutoConfigurationExclusion(AUTO_CONFIGURATION, PROVIDED_TYPES));
    }

}
