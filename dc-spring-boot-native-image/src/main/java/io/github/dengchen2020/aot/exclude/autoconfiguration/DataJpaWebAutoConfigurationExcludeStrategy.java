package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.Collection;
import java.util.List;

/**
 * 引入了 dc-jpa（{@code JpaAutoConfiguration} 在 classpath）且用户代码没有使用
 * {@code @QuerydslPredicate} 时，排除 Spring Data Web 的 {@code DataWebAutoConfiguration}。
 * <p>没有 dc-jpa 的自动配置时不做任何处理：此时 Spring Data Web 的 {@code Pageable} / {@code Sort}
 * 参数解析等能力可能被其他方式使用，不能按 dc-jpa 的场景裁剪。判定基于用户包字节码中的注解使用，
 * 不依赖运行期实例。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
public final class DataJpaWebAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    private static final String JPA_AUTO_CONFIGURATION = "io.github.dengchen2020.jpa.config.JpaAutoConfiguration";

    private static final String DATA_WEB_AUTO_CONFIGURATION =
            "org.springframework.boot.data.autoconfigure.web.DataWebAutoConfiguration";

    private static final String QUERYDSL_PREDICATE = "org.springframework.data.querydsl.binding.QuerydslPredicate";

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        // 没有引入 dc-jpa 时不执行原有判定
        if (!context.isPresent(JPA_AUTO_CONFIGURATION)) return List.of();
        if (context.basePackages().isEmpty()) return List.of();
        if (!context.isAnyAnnotationUsed(List.of(QUERYDSL_PREDICATE))) {
            return List.of(new AutoConfigurationExclusion(DATA_WEB_AUTO_CONFIGURATION));
        }
        return List.of();
    }

}
