package io.github.dengchen2020.websocket.aot;

import io.github.dengchen2020.aot.utils.AotUtils;
import io.github.dengchen2020.websocket.handler.cluster.ClusterDcWebSocketHandler;
import io.github.dengchen2020.websocket.handler.cluster.ClusterWebSocketMsgListener;
import io.github.dengchen2020.websocket.handler.cluster.WebSocketSendParam;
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
            aotUtils.registerReflection(builder -> builder.onReachableType(ClusterDcWebSocketHandler.class).
                    withMethod("handleMessage", TypeReference.listOf(WebSocketSendParam.class), ExecutableMode.INVOKE),
                    ClusterWebSocketMsgListener.class);
            aotUtils.registerReflection(WebSocketSendParam.class);
            hints.reflection().registerType(WebSocketSendParam.class, builder -> builder.onReachableType(ClusterDcWebSocketHandler.class));
        }
    }
}
