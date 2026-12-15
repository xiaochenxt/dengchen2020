package io.github.dengchen2020.aot.exclude.support;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import org.jspecify.annotations.NullMarked;
import org.springframework.beans.factory.aot.AotServices;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.io.support.SpringFactoriesLoader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 按 {@link AutoConfigurationExcludeStrategy} 的判定结果排除自动配置。
 * <p>注册在 {@code META-INF/spring/aot.factories}，只以类名字符串出现，静态不可达，不会被拉进运行期镜像。</p>
 *
 * @author xiaochen
 * @since 2026/12/13
 */
@NullMarked
final class DefaultAutoConfigurationExcludeApplier implements AutoConfigurationExcludeApplier {

    @Override
    public Set<String> apply(ConfigurableEnvironment environment, SpringApplication application) {
        if (!environment.getProperty(AutoConfigurationExcludeKeys.ENABLED, Boolean.class, true)) return Set.of();
        var classLoader = application.getClassLoader();
        var keep = names(environment, AutoConfigurationExcludeKeys.KEEP);
        var context = new DefaultAutoConfigurationExcludeContext(environment, classLoader, basePackages(application));
        var applied = new LinkedHashMap<String, List<String>>();
        var hintTypes = new LinkedHashMap<String, List<String>>();
        for (var strategy : loadStrategies(classLoader)) {
            for (var exclusion : strategy.getExclusions(context)) {
                var autoConfiguration = exclusion.autoConfiguration();
                if (keep.contains(autoConfiguration) || !context.isPresent(autoConfiguration)) continue;
                applied.putIfAbsent(autoConfiguration, exclusion.types());
                if (!exclusion.hintTypes().isEmpty()) {
                    hintTypes.putIfAbsent(autoConfiguration, exclusion.hintTypes());
                }
            }
        }
        if (applied.isEmpty()) return Set.of();
        var merged = new LinkedHashSet<>(names(environment, AutoConfigurationExcludeKeys.EXCLUDE_PROPERTY));
        merged.addAll(applied.keySet());
        var source = new HashMap<String, Object>();
        source.put(AutoConfigurationExcludeKeys.EXCLUDE_PROPERTY, String.join(",", merged));
        source.put(AutoConfigurationExcludeKeys.APPLIED, applied);
        source.put(AutoConfigurationExcludeKeys.HINT_TYPES, hintTypes);
        environment.getPropertySources().addFirst(new MapPropertySource(AutoConfigurationExcludeKeys.SOURCE_NAME, source));
        // 供 RuntimeHintsRegistrar 阶段（无法访问 Environment）读取需要移除的反射提示
        var removedHints = hintTypes.values().stream().flatMap(List::stream).distinct().toList();
        if (!removedHints.isEmpty()) System.setProperty(AutoConfigurationExcludeKeys.HINT_TYPES, String.join(",", removedHints));
        return applied.keySet();
    }

    private static List<AutoConfigurationExcludeStrategy> loadStrategies(ClassLoader classLoader) {
        var strategies = new ArrayList<>(SpringFactoriesLoader
                .forResourceLocation(AotServices.FACTORIES_RESOURCE_LOCATION, classLoader)
                .load(AutoConfigurationExcludeStrategy.class));
        AnnotationAwareOrderComparator.sort(strategies);
        return strategies;
    }

    private static Set<String> basePackages(SpringApplication application) {
        var packages = new LinkedHashSet<String>();
        var mainClass = application.getMainApplicationClass();
        if (mainClass == null) return packages;
        packages.add(mainClass.getPackageName());
        // @SpringBootApplication 的 scanBasePackages 是 @ComponentScan.basePackages 的别名
        var componentScan = AnnotatedElementUtils.findMergedAnnotation(mainClass, ComponentScan.class);
        if (componentScan != null) Collections.addAll(packages, componentScan.basePackages());
        packages.remove("");
        return packages;
    }

    private static Set<String> names(ConfigurableEnvironment environment, String key) {
        var names = new LinkedHashSet<String>();
        for (var value : Binder.get(environment).bind(key, Bindable.listOf(String.class)).orElse(List.of())) {
            if (!value.isBlank()) names.add(value.trim());
        }
        return names;
    }

}
