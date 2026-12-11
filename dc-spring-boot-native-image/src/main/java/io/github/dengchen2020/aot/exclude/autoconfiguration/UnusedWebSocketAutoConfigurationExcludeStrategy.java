package io.github.dengchen2020.aot.exclude.autoconfiguration;

import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeContext;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExcludeStrategy;
import io.github.dengchen2020.aot.exclude.AutoConfigurationExclusion;

import java.util.Collection;
import java.util.List;

/**
 * 用户代码没有使用 {@code @WebSocketMapping}（类级注解，标记 WebSocket 端点）时，
 * 排除 dc websocket 的 {@code SpringWebSocketAutoConfiguration}。
 * <p>该自动配置由 {@code AutoConfiguration.imports} 注册，可直接走 {@code spring.autoconfigure.exclude}，
 * 其 {@code @EnableWebSocket} 与 {@code @Bean} 产物都不会进入镜像。判定基于用户包字节码中的注解使用，
 * 不依赖运行期实例。</p>
 *
 * @author xiaochen
 * @since 2026/12/11
 */
public final class UnusedWebSocketAutoConfigurationExcludeStrategy implements AutoConfigurationExcludeStrategy {

    private static final String WEBSOCKET_MAPPING = "io.github.dengchen2020.websocket.annotation.WebSocketMapping";

    private static final String AUTO_CONFIGURATION =
            "io.github.dengchen2020.websocket.config.SpringWebSocketAutoConfiguration";

    private static final String SERVER_CONTAINER =
            "org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean";

    @Override
    public Collection<AutoConfigurationExclusion> getExclusions(AutoConfigurationExcludeContext context) {
        if (context.isAnyAnnotationUsed(List.of(WEBSOCKET_MAPPING))) return List.of();
        if (!context.isPresent(AUTO_CONFIGURATION)) return List.of();
        return List.of(new AutoConfigurationExclusion(AUTO_CONFIGURATION, List.of(SERVER_CONTAINER)));
    }

}
