package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * 内置策略：用户代码未引用自动配置提供的任何 bean 类型时排除该自动配置。
 * <p>规则见 {@link AutoConfigurationExcludeRules}；被保留的自动配置所依赖的自动配置一并保留；
 * 用户包为空时不做任何判定。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
public final class UnusedBeanAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        if (context.basePackages().isEmpty()) return List.of();
        var rules = AutoConfigurationExcludeRules.rules();
        var retained = retained(rules, context);
        var exclusions = new ArrayList<AutoConfigurationExclusion>();
        for (var rule : rules) {
            if (retained.contains(rule.autoConfiguration()) || !context.isPresent(rule.autoConfiguration())) continue;
            exclusions.add(new AutoConfigurationExclusion(rule.autoConfiguration(), rule.types()));
        }
        return exclusions;
    }

    /**
     * @return 被用户代码引用而必须保留的自动配置类，含其依赖链
     */
    private static LinkedHashSet<String> retained(List<AutoConfigurationExcludeRules.Rule> rules,
                                                  AutoConfigurationExcludeContext context) {
        var retained = new LinkedHashSet<String>();
        var pending = new ArrayDeque<String>();
        for (var rule : rules) {
            if (context.isAnyTypeReferenced(rule.types())) pending.add(rule.autoConfiguration());
        }
        while (!pending.isEmpty()) {
            var autoConfiguration = pending.poll();
            if (!retained.add(autoConfiguration)) continue;
            for (var rule : rules) {
                if (rule.autoConfiguration().equals(autoConfiguration)) pending.addAll(rule.dependsOn());
            }
        }
        return retained;
    }

}
