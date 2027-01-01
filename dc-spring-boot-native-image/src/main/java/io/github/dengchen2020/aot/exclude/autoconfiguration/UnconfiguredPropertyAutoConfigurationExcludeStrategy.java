package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AotBeanSupport;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.ArrayList;
import java.util.Collection;

/**
 * 内置策略：指定属性前缀下没有任何配置时排除对应自动配置。
 * <p>规则见 {@link AutoConfigurationExcludeRules#propertyRules()}；属性来源覆盖配置文件、系统属性与环境变量。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
public final class UnconfiguredPropertyAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        var exclusions = new ArrayList<AutoConfigurationExclusion>();
        for (var rule : AutoConfigurationExcludeRules.propertyRules()) {
            if (!context.isPresent(rule.autoConfiguration())) continue;
            if (AotBeanSupport.isAnyPropertyConfigured(context.environment(), rule.propertyPrefixes())) continue;
            exclusions.add(new AutoConfigurationExclusion(rule.autoConfiguration(), rule.types()));
        }
        return exclusions;
    }

}
