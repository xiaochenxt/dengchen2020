package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import org.apache.commons.logging.Log;
import org.jspecify.annotations.NullMarked;
import org.springframework.beans.factory.aot.AotServices;
import org.springframework.boot.EnvironmentPostProcessor;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.logging.DeferredLogFactory;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.aot.AbstractAotProcessor;
import org.springframework.core.Ordered;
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
 * 在 process-aot 阶段按 {@link AutoConfigurationExcludeStrategy} 的判定结果排除自动配置。
 * <p>此时自动配置尚未解析，{@code spring.autoconfigure.exclude} 仍可生效，被排除的自动配置类完全不会进入容器，
 * 其 {@code @Import}、BeanPostProcessor 与反射提示都不会进镜像。</p>
 * <p>仅在 AOT 处理期生效（{@link AbstractAotProcessor#AOT_PROCESSING}），JVM 运行期行为不变；
 * 排除结果由 {@link AutoConfigurationExcludeAotProcessor} 在构建期校验，仍有 bean 依赖时直接报错。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
@NullMarked
public final class AutoConfigurationExcludeEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    /** 环境后处理器早于日志系统初始化，必须用延迟日志，否则输出会丢。 */
    private final Log log;

    /** 是否启用自动配置排除策略。 */
    static final String ENABLED = "dc.aot.auto-exclude.enabled";

    /** 强制保留的自动配置类全限定名，不参与任何策略的判定结果。 */
    static final String KEEP = "dc.aot.auto-exclude.keep";

    /** 本处理器实际排除的自动配置类 → 其提供的类型，交给校验阶段使用。 */
    static final String APPLIED = "dc.aot.auto-exclude.applied";

    /** 被排除自动配置需要一并移除的反射提示类型 → 所属自动配置类，交给 AOT 阶段使用。 */
    public static final String HINT_TYPES = "dc.aot.auto-exclude.hint-types";

    /** 承载排除结果的属性源名，校验阶段据此读取，避免用户伪造。 */
    static final String SOURCE_NAME = "dcAotAutoExclude";

    private static final String EXCLUDE_PROPERTY = "spring.autoconfigure.exclude";

    public AutoConfigurationExcludeEnvironmentPostProcessor(DeferredLogFactory logFactory) {
        this.log = logFactory.getLog(AutoConfigurationExcludeEnvironmentPostProcessor.class);
    }

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        if (!Boolean.parseBoolean(System.getProperty(AbstractAotProcessor.AOT_PROCESSING))) return;
        if (!environment.getProperty(ENABLED, Boolean.class, true)) return;
        var classLoader = application.getClassLoader();
        var keep = names(environment, KEEP);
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
        if (applied.isEmpty()) return;
        var merged = new LinkedHashSet<>(names(environment, EXCLUDE_PROPERTY));
        merged.addAll(applied.keySet());
        var source = new HashMap<String, Object>();
        source.put(EXCLUDE_PROPERTY, String.join(",", merged));
        source.put(APPLIED, applied);
        source.put(HINT_TYPES, hintTypes);
        environment.getPropertySources().addFirst(new MapPropertySource(SOURCE_NAME, source));
        // 供 RuntimeHintsRegistrar 阶段（无法访问 Environment）读取需要移除的反射提示
        var removedHints = hintTypes.values().stream().flatMap(List::stream).distinct().toList();
        if (!removedHints.isEmpty()) {
            System.setProperty(HINT_TYPES, String.join(",", removedHints));
        }
        log.info("[dc-aot] 已排除未使用的自动配置：" + applied.keySet());
    }

    @Override
    public int getOrder() {
        // 必须晚于 ConfigDataEnvironmentPostProcessor，属性才已就绪
        return Ordered.LOWEST_PRECEDENCE;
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
