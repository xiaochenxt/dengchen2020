package io.github.dengchen2020.websocket.aot;

import io.github.dengchen2020.aot.utils.AotUtils;
import io.github.dengchen2020.websocket.handler.cluster.ClusterDcWebSocketHandler;
import io.github.dengchen2020.websocket.handler.cluster.ClusterWebSocketMsgListener;
import io.github.dengchen2020.websocket.handler.cluster.WebSocketTemplate;
import org.springframework.aot.hint.ExecutableMode;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;
import org.springframework.aot.hint.TypeReference;

/**
 * @author xiaochen
 * @since 2025/5/23
 */
class WebSocketRuntimeHintsRegistrar implements RuntimeHintsRegistrar {

    @Override
    public void registerHints(RuntimeHints hints, ClassLoader classLoader) {
        AotUtils aotUtils = new AotUtils(hints, classLoader);
        if (aotUtils.isPresent("org.springframework.data.redis.listener.adapter.MessageListenerAdapter")) {
            Class<?> webSocketSendParam;
            try {
                webSocketSendParam = classLoader.loadClass("io.github.dengchen2020.websocket.handler.cluster.WebSocketSendParam");
            } catch (ClassNotFoundException e) {
                throw new RuntimeException("未找到WebSocketSendParam类", e);
            }
            aotUtils.registerReflection(builder -> builder.onReachableType(ClusterDcWebSocketHandler.class).
                    withMethod("handleMessage", TypeReference.listOf(webSocketSendParam), ExecutableMode.INVOKE),
                    ClusterWebSocketMsgListener.class);
            aotUtils.registerReflection(webSocketSendParam);
            hints.reflection().registerType(webSocketSendParam, builder -> builder.onReachableType(WebSocketTemplate.class));
        }
    }
}
