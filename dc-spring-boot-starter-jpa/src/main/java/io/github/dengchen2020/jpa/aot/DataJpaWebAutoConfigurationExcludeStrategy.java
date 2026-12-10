package io.github.dengchen2020.jpa.aot;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.Collection;
import java.util.Collections;
import java.util.List;

/**
 * 排除DataWeb自动配置
 * @author xiaochen
 * @since 2026/12/10
 */
class DataJpaWebAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        if (context.basePackages().isEmpty()) return List.of();
        if (!context.isAnyAnnotationUsed(List.of("org.springframework.data.querydsl.binding.QuerydslPredicate"))) {
            return Collections.singleton(new AutoConfigurationExclusion("org.springframework.boot.data.autoconfigure.web.DataWebAutoConfiguration"));
        }
        return List.of();
    }
}
