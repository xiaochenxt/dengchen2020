package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * 内置策略：用户代码未使用 {@code @HttpExchange} 且未引用 HTTP service 注册表类型时，排除 HTTP service 客户端自动配置。
 * <p>判定依据是用户包（含同包名的业务二方库）字节码；用户包为空时不做任何判定。</p>
 *
 * @author xiaochen
 * @since 2026/12/10
 */
public final class UnusedHttpServiceAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    private static final List<String> HTTP_EXCHANGE_ANNOTATIONS = List.of(
            "org.springframework.web.service.annotation.HttpExchange");

    private static final List<String> HTTP_SERVICE_TYPES = List.of(
            "org.springframework.web.service.registry.HttpServiceProxyRegistry",
            "org.springframework.web.service.registry.HttpServiceProxyRegistryFactoryBean",
            "org.springframework.web.service.registry.HttpServiceGroup",
            "org.springframework.web.service.registry.ImportHttpServices");

    private static final String CLIENT_AUTO_CONFIGURATION =
            "org.springframework.boot.restclient.autoconfigure.service.HttpServiceClientAutoConfiguration";

    private static final String PROPERTIES_AUTO_CONFIGURATION =
            "org.springframework.boot.http.client.autoconfigure.service.HttpServiceClientPropertiesAutoConfiguration";

    private static final List<String> CLIENT_TYPES = List.of(
            "org.springframework.web.service.registry.HttpServiceProxyRegistry",
            "org.springframework.boot.http.client.autoconfigure.service.HttpServiceClientProperties");

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        if (context.basePackages().isEmpty()) return List.of();
        if (context.isAnyAnnotationUsed(HTTP_EXCHANGE_ANNOTATIONS)) return List.of();
        if (context.isAnyTypeReferenced(HTTP_SERVICE_TYPES)) return List.of();
        var exclusions = new ArrayList<AutoConfigurationExclusion>();
        if (context.isPresent(CLIENT_AUTO_CONFIGURATION)) {
            exclusions.add(new AutoConfigurationExclusion(CLIENT_AUTO_CONFIGURATION, CLIENT_TYPES));
        }
        if (context.isPresent(PROPERTIES_AUTO_CONFIGURATION)) {
            exclusions.add(new AutoConfigurationExclusion(PROPERTIES_AUTO_CONFIGURATION, CLIENT_TYPES));
        }
        return exclusions;
    }

}
