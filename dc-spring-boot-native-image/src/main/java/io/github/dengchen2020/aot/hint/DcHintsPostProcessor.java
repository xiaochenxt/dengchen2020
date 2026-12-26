package io.github.dengchen2020.aot.hint;

import io.github.dengchen2020.aot.exclude.support.AutoConfigurationExcludeKeys;
import io.github.dengchen2020.aot.utils.AotUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.TypeReference;
import org.springframework.beans.factory.aot.AotServices;
import org.springframework.core.annotation.AnnotationAwareOrderComparator;
import org.springframework.core.io.support.SpringFactoriesLoader;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 统一注册和移除反射与代理提示，必须用 {@code @ImportRuntimeHints} 注册而不是 {@code aot.factories}：
 * 后者的 registrar 之间没有可靠顺序，而 {@code @ImportRuntimeHints} 的 registrar 排在 {@code aot.factories}
 * 的 registrar 之后；再配合 {@link DcHintsPostProcessorConfiguration} 上的 {@code @AutoConfigureOrder(LOWEST_PRECEDENCE)}
 * 排在所有 Spring 自动配置的 registrar 之后，此时目标条目已经存在，才能安全移除。
 *
 * <ul>
 *     <li>被排除自动配置注册的提示（{@code AutoConfigurationExcludeStrategy} 的 {@code hintTypes}，
 *     如 {@code RedisRuntimeHints} 为响应式 Redis 注册的类型），由 {@link AutoConfigurationExcludeKeys#HINT_TYPES}
 *     读取（该阶段之后的 registrar 拿不到 {@code Environment}）</li>
 *     <li>各模块注册在 {@code aot.factories} 的 {@link RuntimeHintsPostProcessor}</li>
 * </ul>
 *
 * @author xiaochen
 * @since 2026/11/28
 */
final class DcHintsPostProcessor implements RuntimeHintsRegistrar {

    private static final Logger log = LoggerFactory.getLogger(DcHintsPostProcessor.class);

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        var aotUtils = new AotUtils(hints, classLoader);
        removeExcludedAutoConfigurationHints(aotUtils);
        applyPostProcessors(aotUtils, classLoader);
        removeYamlHints(aotUtils);
        removePropertyEditorHints(aotUtils);
    }

    /**
     * 移除被排除自动配置注册的反射提示与 JDK 代理提示。
     */
    private static void removeExcludedAutoConfigurationHints(AotUtils aotUtils) {
        var value = System.getProperty(AutoConfigurationExcludeKeys.HINT_TYPES);
        if (value == null || value.isBlank()) return;
        var names = Arrays.stream(value.split(",")).map(String::trim).filter(name -> !name.isEmpty())
                .collect(Collectors.toSet());
        var types = aotUtils.getRawReflectionHints();
        if (types != null) {
            names.forEach(name -> types.remove(TypeReference.of(name)));
        }
        // 代理提示（如 registerJdkProxy(ReactiveRedisConnection)）不在反射 types 里，需单独移除
        var jdkProxies = aotUtils.getRawJdkProxies();
        if (jdkProxies != null) {
            jdkProxies.removeIf(hint -> hint.getProxiedInterfaces().stream()
                    .anyMatch(reference -> names.contains(reference.getName())));
        }
    }

    /**
     * 执行各模块注册的提示后处理器。
     */
    private static void applyPostProcessors(AotUtils aotUtils, ClassLoader classLoader) {
        var postProcessors = SpringFactoriesLoader
                .forResourceLocation(AotServices.FACTORIES_RESOURCE_LOCATION, classLoader)
                .load(RuntimeHintsPostProcessor.class);
        AnnotationAwareOrderComparator.sort(postProcessors);
        postProcessors.forEach(postProcessor -> postProcessor.postProcess(aotUtils));
    }

    private static void removeYamlHints(AotUtils aotUtils){
        try {
            if (aotUtils.findResources("", name -> name.endsWith(".yaml") || name.endsWith(".yml")).isEmpty()) {
                var removeList = List.of("org.yaml.snakeyaml.Yaml");
                var types = aotUtils.getRawReflectionHints();
                if (types != null) {
                    removeList.forEach(c -> types.remove(TypeReference.of(c)));
                }
                log.info("未使用yaml，已移除相关反射提示");
            }
        } catch (IOException ignored) {}
    }

    /**
     * 大部分用户用不到 {@code @Value} 绑定 MediaType 却为此引入 AWT，移除 {@code ResourceEditor} {@code MediaTypeEditor}
     */
    private static void removePropertyEditorHints(AotUtils aotUtils){
        var types = aotUtils.getRawReflectionHints();
        if (types != null) {
            types.remove(TypeReference.of("org.springframework.core.io.ResourceEditor"));
            types.remove(TypeReference.of("org.springframework.http.MediaTypeEditor"));
        }
    }

}
