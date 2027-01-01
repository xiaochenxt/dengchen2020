package io.github.dengchen2020.websocket.handler.cluster;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.connection.Message;
import org.springframework.data.redis.connection.MessageListener;
import org.springframework.web.socket.CloseStatus;

import java.nio.ByteBuffer;

import static io.github.dengchen2020.websocket.handler.cluster.WebSocketSendParam.*;

/**
 * 集群websocket服务器通知
 *
 * @author xiaochen
 * @since 2023/7/18
 */
@NullMarked
final class ClusterWebSocketMsgListener implements MessageListener {

    private static final Logger log = LoggerFactory.getLogger(ClusterWebSocketMsgListener.class);

    private final ClusterDcWebSocketHandler clusterSpringWebSocketHandler;

    ClusterWebSocketMsgListener(ClusterDcWebSocketHandler clusterSpringWebSocketHandler) {
        this.clusterSpringWebSocketHandler = clusterSpringWebSocketHandler;
    }

    @Override
    public void onMessage(Message message, byte @Nullable [] pattern) {
        var sendParam = WebSocketSendParamSerializer.INSTANCE.deserialize(message.getBody());
        if (sendParam != null) handleMessage(sendParam);
    }

    void handleMessage(WebSocketSendParam sendParam) {
        switch (sendParam.type()) {
            case TYPE_CLOSE -> {
                if (sendParam.userId() != null) {
                    clusterSpringWebSocketHandler.closeNoPublish(sendParam.userId(), new CloseStatus(sendParam.closeCode(), sendParam.closeReason()));
                }else if (sendParam.tenantId() != null) {
                    clusterSpringWebSocketHandler.closeNoPublish(sendParam.tenantId(), new CloseStatus(sendParam.closeCode(), sendParam.closeReason()));
                }
            }
            case TYPE_USER -> {
                if (sendParam.userId() == null) {
                    log.warn("websocket发送消息异常，用户id为null，msg：{}", new String(sendParam.msg()));
                    return;
                }
                switch (sendParam.msgType()) {
                    case MSG_TYPE_TEXT -> clusterSpringWebSocketHandler.sendNoPublish(sendParam.userId(), new String(sendParam.msg()));
                    case MSG_TYPE_BINARY -> clusterSpringWebSocketHandler.sendNoPublish(sendParam.userId(), ByteBuffer.wrap(sendParam.msg()));
                }
            }
            case TYPE_TENANT -> {
                if (sendParam.tenantId() == null) {
                    log.warn("websocket发送消息异常，租户id为null，msg：{}", new String(sendParam.msg()));
                    return;
                }
                switch (sendParam.msgType()) {
                    case MSG_TYPE_TEXT -> clusterSpringWebSocketHandler.sendNoPublish(sendParam.tenantId(), new String(sendParam.msg()));
                    case MSG_TYPE_BINARY -> clusterSpringWebSocketHandler.sendNoPublish(sendParam.tenantId(), ByteBuffer.wrap(sendParam.msg()));
                }
            }
            case TYPE_ALL -> {
                switch (sendParam.msgType()) {
                    case MSG_TYPE_TEXT -> clusterSpringWebSocketHandler.sendToAllNoPublish(new String(sendParam.msg()));
                    case MSG_TYPE_BINARY -> clusterSpringWebSocketHandler.sendToAllNoPublish(ByteBuffer.wrap(sendParam.msg()));
                }
            }
        }
    }

}
