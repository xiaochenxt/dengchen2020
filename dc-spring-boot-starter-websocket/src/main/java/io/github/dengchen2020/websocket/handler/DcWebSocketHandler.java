package io.github.dengchen2020.websocket.handler;

import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.*;
import org.springframework.web.socket.handler.SessionLimitExceededException;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.security.Principal;

@NullMarked
public interface DcWebSocketHandler {

    Logger log = LoggerFactory.getLogger(DcWebSocketHandler.class);

    PingMessage pingMessage = new PingMessage();

    String CONCURRENT_DECORATOR = "concurrentDecorator";

    /**
     * 获取客户端信息
     *
     * @param session websocket会话
     * @return 客户端信息
     */
    @Nullable
    default Principal getClientInfo(WebSocketSession session) {
        return session.getPrincipal();
    }

    /**
     * 关闭连接
     *
     * @param session websocket会话
     * @param closeStatus 关闭原因
     */
    default void close(WebSocketSession session, CloseStatus closeStatus) {
        try {
            session.close(closeStatus);
        } catch (IOException e) {
            log.error("关闭连接失败，异常信息：{}", e.toString());
        }
    }

    /**
     * 关闭连接
     *
     * @param session websocket会话
     */
    default void close(WebSocketSession session) {
        try {
            session.close();
        } catch (IOException e) {
            log.error("关闭连接失败，异常信息：{}", e.toString());
        }
    }

    /**
     * 发送ping消息
     *
     * @param session websocket会话
     */
    default void sendPing(WebSocketSession session) {
        try {
            getConcurrentDecorator(session).sendMessage(pingMessage);
        } catch (SessionLimitExceededException e) {
            close(session, e.getStatus());
        } catch (Exception e) {
            if (session.isOpen()) log.error("发送ping消息失败，异常信息：{}", e.toString());
        }
    }

    /**
     * 获取可并发发送消息的{@link WebSocketSession}
     *
     * @param session websocket会话
     * @return {@link WebSocketSession}
     */
    private WebSocketSession getConcurrentDecorator(WebSocketSession session) {
        return (WebSocketSession) session.getAttributes().getOrDefault(CONCURRENT_DECORATOR, session);
    }

    /**
     * 向用户发送文本消息
     *
     * @param session websocket会话
     * @param message 文本消息
     */
    default void send(WebSocketSession session, String message) {
        send(session, message, true);
    }

    /**
     * 向用户发送文本消息
     *
     * @param session websocket会话
     * @param message 文本消息
     * @param isLast 这是否是一个完整消息的最后一部分，true：已发送完一个完整的消息，false：消息只发了一部分，还没发完
     */
    default void send(WebSocketSession session, String message, boolean isLast) {
        send(session, new TextMessage(message, isLast));
    }

    /**
     * 向用户发送文本消息
     *
     * @param session websocket会话
     * @param message 文本消息
     */
    default void send(WebSocketSession session, TextMessage message) {
        try {
            getConcurrentDecorator(session).sendMessage(message);
        } catch (SessionLimitExceededException e) {
            close(session, e.getStatus());
        } catch (Exception e) {
            if (session.isOpen()) log.error("发送文本消息失败：{}，异常信息：{}", message, e.toString());
        }
    }

    /**
     * 向用户发送二进制数据消息
     *
     * @param session    websocket会话
     * @param byteBuffer 二进制数据
     */
    default void send(WebSocketSession session, ByteBuffer byteBuffer) {
        send(session, byteBuffer, true);
    }

    /**
     * 向用户发送二进制数据消息
     *
     * @param session    websocket会话
     * @param byteBuffer 二进制数据
     * @param isLast 这是否是一个完整消息的最后一部分，true：已发送完一个完整的消息，false：消息只发了一部分，还没发完
     */
    default void send(WebSocketSession session, ByteBuffer byteBuffer, boolean isLast) {
        try {
            getConcurrentDecorator(session).sendMessage(new BinaryMessage(byteBuffer.duplicate(), isLast));
        } catch (SessionLimitExceededException e) {
            close(session, e.getStatus());
        } catch (Exception e) {
            if (session.isOpen()) log.error("发送二进制数据消息失败：{}，异常信息：{}", byteBuffer, e.toString());
        }
    }

}
