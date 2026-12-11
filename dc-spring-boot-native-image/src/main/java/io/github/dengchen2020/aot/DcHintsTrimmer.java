package io.github.dengchen2020.aot;

import io.github.dengchen2020.aot.exclude.autoconfiguration.AutoConfigurationExcludeEnvironmentPostProcessor;
import io.github.dengchen2020.aot.utils.AotUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.TypeReference;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * 统一移除多余的反射与代理提示，必须用 {@code @ImportRuntimeHints} 注册而不是 {@code aot.factories}：
 * 后者的 registrar 之间没有可靠顺序，而 {@code @ImportRuntimeHints} 的 registrar 排在 {@code aot.factories}
 * 的 registrar 之后，此时目标条目已经存在，才能安全移除。
 *
 * <ul>
 *     <li>大部分用户用不到 {@code @Value} 绑定 MediaType 却为此引入 AWT，移除 {@code ResourceEditor} /
 *     {@code MediaTypeEditor} 的反射注册（受 {@value #KEY} 开关控制，默认开启）</li>
 *     <li>被排除自动配置注册的提示（{@code AutoConfigurationExcludeStrategy} 的 {@code hintTypes}，
 *     如 {@code RedisRuntimeHints} 为响应式 Redis 注册的类型），由
 *     {@link AutoConfigurationExcludeEnvironmentPostProcessor} 写入系统属性
 *     {@link AutoConfigurationExcludeEnvironmentPostProcessor#HINT_TYPES}
 *     （该阶段之后的 registrar 拿不到 {@code Environment}）</li>
 * </ul>
 *
 * @author xiaochen
 * @since 2026/11/28
 */
public final class DcHintsTrimmer implements RuntimeHintsRegistrar {

    private static final String KEY = "dc.native.trim-property-editor-hints";
    private static final Logger log = LoggerFactory.getLogger(DcHintsTrimmer.class);

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        var aotUtils = new AotUtils(hints, classLoader);
        removeExcludedAutoConfigurationHints(aotUtils);
        removeYaml(aotUtils);
        if (!isEnabled(classLoader)) {
            return;
        }
        try {
            var types = aotUtils.getRawReflectionHints();
            types.remove(TypeReference.of("org.springframework.core.io.ResourceEditor"));
            types.remove(TypeReference.of("org.springframework.http.MediaTypeEditor"));
        } catch (Exception ignored) {
            // 内部字段结构变化时静默降级，不影响构建
        }
    }

    /**
     * 移除被排除自动配置注册的反射提示与 JDK 代理提示。
     */
    private static void removeExcludedAutoConfigurationHints(AotUtils aotUtils) {
        var value = System.getProperty(AutoConfigurationExcludeEnvironmentPostProcessor.HINT_TYPES);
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

    private static boolean isEnabled(ClassLoader classLoader) {
        var value = System.getProperty(KEY);
        if (value != null) return Boolean.parseBoolean(value);
        var loader = (classLoader != null) ? classLoader : DcHintsTrimmer.class.getClassLoader();
        var properties = new Properties();
        try (var in = loader.getResourceAsStream("application.properties")) {
            if (in != null) {
                properties.load(in);
            }
        } catch (IOException ignored) {
            // 读不到就用默认值
        }
        return Boolean.parseBoolean(properties.getProperty(KEY, "true"));
    }

    private static void removeYaml(AotUtils aotUtils){
        try {
            if (aotUtils.findResources("", name -> name.endsWith(".yaml") || name.endsWith(".yml")).isEmpty()) {
                var removeList = List.of("org.yaml.snakeyaml.Yaml",
                        "org.springframework.boot.env.YamlPropertySourceLoader");
                var types = aotUtils.getRawReflectionHints();
                if (types != null) {
                    removeList.forEach(c -> types.remove(TypeReference.of(c)));
                }
                log.info("未使用yaml，已移除相关反射提示");
            }
        } catch (IOException ignored) {}
    }

}
