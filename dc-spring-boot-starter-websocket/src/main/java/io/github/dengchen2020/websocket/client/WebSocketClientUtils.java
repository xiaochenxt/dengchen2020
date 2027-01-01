package io.github.dengchen2020.websocket.client;

import jakarta.websocket.ContainerProvider;
import jakarta.websocket.WebSocketContainer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.VirtualThreadTaskExecutor;
import org.springframework.http.HttpHeaders;
import org.springframework.web.socket.*;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.WebSocketHandlerDecorator;

import javax.net.ssl.SSLContext;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;

/**
 * websocket客户端工具类
 * @author xiaochen
 * @since 2025/4/24
 */
public class WebSocketClientUtils {

    private static final AsyncTaskExecutor defaultExecutor = new VirtualThreadTaskExecutor("ws-client-");

    private static final WebSocketContainer webSocketContainer;

    static {
        webSocketContainer = ContainerProvider.getWebSocketContainer();
        if (webSocketContainer == null) throw new IllegalStateException("未找到可用的websocket客户端容器实现");
        webSocketContainer.setDefaultMaxTextMessageBufferSize(65536);
        webSocketContainer.setDefaultMaxBinaryMessageBufferSize(65536);
        webSocketContainer.setDefaultMaxSessionIdleTimeout(0);
        webSocketContainer.setAsyncSendTimeout(10000);
    }

    /**
     * 创建一个websocket客户端
     *
     * @return {@link StandardWebSocketClient}
     */
    public static StandardWebSocketClient createClient() {
        return createClient(null, null);
    }

    /**
     * 创建一个websocket客户端
     *
     * @return {@link StandardWebSocketClient}
     */
    public static StandardWebSocketClient createClient(Map<String, Object> userProperties, SSLContext sslContext) {
        var client = new StandardWebSocketClient(webSocketContainer);
        client.setTaskExecutor(defaultExecutor);
        if (userProperties != null) client.setUserProperties(userProperties);
        if (sslContext != null) client.setSslContext(sslContext);
        return client;
    }

    /**
     * 创建一个websocket客户端会话，会话用完后需由调用方关闭
     *
     * @param url                  websocket连接地址
     * @param webSocketHttpHeaders websocket请求头
     * @param webSocketHandler     websocket处理器
     * @return {@link WebSocketSession}
     */
    public static WebSocketSession createSession(String url, WebSocketHttpHeaders webSocketHttpHeaders, WebSocketHandler webSocketHandler) {
        var session = createClient().execute(webSocketHandler, webSocketHttpHeaders, URI.create(url)).join();
        return wrap(session);
    }

    /**
     * 创建一个websocket客户端会话，会话用完后需由调用方关闭
     *
     * @param url              websocket连接地址
     * @param webSocketHandler websocket处理器
     * @return {@link WebSocketSession}
     */
    public static WebSocketSession createSession(String url, WebSocketHandler webSocketHandler) {
        return createSession(url, null, webSocketHandler);
    }

    /**
     * 使用 {@link ConcurrentWebSocketSessionDecorator} 包装
     *
     * @param session {@link WebSocketSession}
     * @return {@link ConcurrentWebSocketSessionDecorator}
     */
    public static WebSocketSession wrap(WebSocketSession session) {
        var bufferLimit = Math.min(128 * 1024, Math.max(session.getTextMessageSizeLimit(), session.getBinaryMessageSizeLimit()) * 2);
        return new ConcurrentWebSocketSessionDecorator(session,1000 * 10,bufferLimit);
    }

    /**
     * 创建一个掉线自动重连的websocket客户端会话，会话用完后需由调用方关闭
     *
     * @param url              websocket连接地址
     * @param webSocketHandler websocket处理器
     * @param maxReconnectAttempts 最多尝试重连次数
     * @return {@link WebSocketSession}
     */
    public static WebSocketSession createSession(String url, WebSocketHandler webSocketHandler, int maxReconnectAttempts) {
        return createSession(url, null, webSocketHandler, maxReconnectAttempts);
    }

    /**
     * 创建一个掉线自动重连的websocket客户端会话，会话用完后需由调用方关闭
     *
     * @param url              websocket连接地址
     * @param webSocketHttpHeaders websocket请求头
     * @param webSocketHandler websocket处理器
     * @param maxReconnectAttempts 最多尝试重连次数
     * @return {@link WebSocketSession}
     */
    public static WebSocketSession createSession(String url, WebSocketHttpHeaders webSocketHttpHeaders, WebSocketHandler webSocketHandler, int maxReconnectAttempts) {
        return new WebSocketSessionReconnectSupport(url, webSocketHttpHeaders, webSocketHandler, maxReconnectAttempts);
    }

    public static class WebSocketSessionReconnectSupport implements WebSocketSession {

        private static final Logger log = LoggerFactory.getLogger(WebSocketClientUtils.class);

        private volatile WebSocketSession session;

        private final AtomicBoolean reconnecting = new AtomicBoolean();

        private final int maxReconnectAttempts;

        public WebSocketSessionReconnectSupport(String url, WebSocketHttpHeaders webSocketHttpHeaders, WebSocketHandler webSocketHandler, Function<CloseStatus, Boolean> isReconnect, int maxReconnectAttempts) {
            this.maxReconnectAttempts = Math.max(maxReconnectAttempts, 1);
            var wrap = new WebSocketHandlerDecorator(webSocketHandler) {
                @Override
                public void afterConnectionClosed(WebSocketSession webSocketSession, CloseStatus closeStatus) throws Exception {
                    super.afterConnectionClosed(webSocketSession, closeStatus);
                    if (!closeStatus.equalsCode(CloseStatus.NORMAL) && isReconnect.apply(closeStatus) && reconnecting.compareAndSet(false, true)) {
                        Thread.ofVirtual().name("websocket-client-reconnect").start(() -> {
                            try {
                                log.info("websocket连接断开，原因：{}，客户端开始重连，url：{}，headers：{}", closeStatus, url, webSocketHttpHeaders);
                                reconnect(url, webSocketHttpHeaders, this, closeStatus);
                            } finally {
                                reconnecting.set(false);
                            }
                        });
                    }
                }
            };
            setSession(createSession(url, wrap));
        }

        public WebSocketSessionReconnectSupport(String url, WebSocketHttpHeaders webSocketHttpHeaders, WebSocketHandler webSocketHandler, int maxReconnectAttempts) {
            this(url, webSocketHttpHeaders, webSocketHandler, (closeStatus -> true), maxReconnectAttempts);
        }

        protected long nextReconnectTime(CloseStatus closeStatus, int attempt) {
            long ms;
            if (closeStatus.equalsCode(CloseStatus.GOING_AWAY)) {
                ms = 1000 * 3;
            } else if (closeStatus.equalsCode(CloseStatus.SERVICE_RESTARTED)) {
                ms = 1000 * 5;
            } else if (closeStatus.equalsCode(CloseStatus.SERVICE_OVERLOAD)) {
                ms = 1500;
            } else {
                return 3000L * (attempt - 1);
            }
            return Math.min(ms * attempt, 1000L * 30);
        }

        private void reconnect(String url, WebSocketHttpHeaders webSocketHttpHeaders, WebSocketHandler webSocketHandler, CloseStatus closeStatus) {
            for (int attempt = 1; attempt <= maxReconnectAttempts; attempt++) {
                try {
                    Thread.sleep(nextReconnectTime(closeStatus, attempt));
                    var newSession = createSession(url, webSocketHttpHeaders, webSocketHandler);
                    if (newSession.isOpen()) {
                        setSession(newSession);
                        log.info("websocket客户端重连成功，url：{}，headers：{}", url, webSocketHttpHeaders);
                        return;
                    }
                } catch (InterruptedException _) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (CompletionException | IllegalStateException e) {
                    if (attempt >= maxReconnectAttempts) {
                        log.error("websocket客户端第{}次重连失败，url：{}，headers：{}，不再重连", attempt, url, webSocketHttpHeaders);
                        return;
                    }
                    if (log.isDebugEnabled()) log.debug("websocket客户端第{}次重连失败，将在{}毫秒后自动重连", attempt, nextReconnectTime(closeStatus, attempt + 1));
                }
            }
        }

        private void setSession(WebSocketSession session) {
            this.session = session;
        }

        @Override
        public String getId() {
            return session.getId();
        }

        @Override
        public URI getUri() {
            return session.getUri();
        }

        @Override
        public HttpHeaders getHandshakeHeaders() {
            return session.getHandshakeHeaders();
        }

        @Override
        public Map<String, Object> getAttributes() {
            return session.getAttributes();
        }

        @Override
        public Principal getPrincipal() {
            return session.getPrincipal();
        }

        @Override
        public InetSocketAddress getLocalAddress() {
            return session.getLocalAddress();
        }

        @Override
        public InetSocketAddress getRemoteAddress() {
            return session.getRemoteAddress();
        }

        @Override
        public String getAcceptedProtocol() {
            return session.getAcceptedProtocol();
        }

        @Override
        public void setTextMessageSizeLimit(int messageSizeLimit) {
            if (!isOpen()) return;
            session.setTextMessageSizeLimit(messageSizeLimit);
        }

        @Override
        public int getTextMessageSizeLimit() {
            return session.getTextMessageSizeLimit();
        }

        @Override
        public void setBinaryMessageSizeLimit(int messageSizeLimit) {
            if (!isOpen()) return;
            session.setBinaryMessageSizeLimit(messageSizeLimit);
        }

        @Override
        public int getBinaryMessageSizeLimit() {
            return session.getBinaryMessageSizeLimit();
        }

        @Override
        public List<WebSocketExtension> getExtensions() {
            return session.getExtensions();
        }

        @Override
        public void sendMessage(WebSocketMessage<?> message) throws IOException {
            if (!isOpen()) return;
            session.sendMessage(message);
        }

        @Override
        public boolean isOpen() {
            return session.isOpen();
        }

        @Override
        public void close() throws IOException {
            session.close();
        }

        @Override
        public void close(CloseStatus status) throws IOException {
            session.close(status);
        }
    }

}
