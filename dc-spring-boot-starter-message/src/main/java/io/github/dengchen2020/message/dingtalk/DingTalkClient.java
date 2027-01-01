package io.github.dengchen2020.message.dingtalk;

import io.github.dengchen2020.core.utils.RestClientUtils;
import io.github.dengchen2020.core.utils.sign.HMACUtils;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.VirtualThreadTaskExecutor;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import tools.jackson.databind.node.ObjectNode;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 钉钉消息客户端
 * @author xiaochen
 * @since 2023/3/11
 */
public class DingTalkClient {

    private static final Logger log = LoggerFactory.getLogger(DingTalkClient.class);

    private final AsyncTaskExecutor executor;

    private static final AsyncTaskExecutor defaultExecutor = new VirtualThreadTaskExecutor("dingTalk-");

    private final String webhook;

    @Nullable
    private final String secret;

    public DingTalkClient(String webhook) {
        this(webhook, null, defaultExecutor);
    }

    public DingTalkClient(String webhook,@Nullable String secret) {
        this(webhook, secret, defaultExecutor);
    }

    public DingTalkClient(String webhook,@Nullable String secret, AsyncTaskExecutor executor) {
        this.webhook = webhook;
        this.secret = secret;
        this.executor = executor;
    }

    /**
     * 发送消息
     *
     * @param message 消息
     * @return
     */
    @NullMarked
    public CompletableFuture<Boolean> send(Message message) {
        return send(message, webhook);
    }

    /**
     * 发送消息
     *
     * @param message 消息
     * @param webhook 地址
     * @return
     */
    @NullMarked
    public CompletableFuture<Boolean> send(Message message, String webhook) {
        return send(message, webhook, secret);
    }

    /**
     * 发送消息
     *
     * @param message 消息
     * @param webhook 地址
     * @param secret  密钥
     * @return
     */
    @NullMarked
    public CompletableFuture<Boolean> send(Message message, String webhook, @Nullable String secret) {
        if (!StringUtils.hasText(webhook)) {
            log.warn("未配置钉钉webhook");
            return CompletableFuture.completedFuture(false);
        }
        return executor.submitCompletable(() -> {
            Map<String, Object> body = Map.of();
            try {
                body = message.toBody();
                String url;
                if (StringUtils.hasText(secret)) {
                    long timestamp = System.currentTimeMillis();
                    url = webhook +"&timestamp=" + timestamp + "&sign=" + URLEncoder.encode(Base64.getEncoder().encodeToString(HMACUtils.sha256(timestamp+"\n"+secret, secret)), StandardCharsets.UTF_8);
                }else {
                    url = webhook;
                }
                var res = RestClientUtils.post().uri(url).contentType(MediaType.APPLICATION_JSON)
                        .body(body).retrieve().body(ObjectNode.class);
                if (res != null && res.get("errcode").asInt() != 0) {
                    log.error("钉钉机器人发送信息失败，参数：{}，webhook：{}，响应信息：{}", body, webhook, res);
                    return false;
                }
            } catch (Exception e) {
                log.error("钉钉机器人发送信息失败，参数：{}，webhook：{}，异常信息：", body, webhook, e);
                return false;
            }
            return true;
        });
    }

    public sealed interface Message {
        /**
         * 转换为请求体
         */
        Map<String, Object> toBody();
    }

    private static Map<String, Object> atBody(String[] atMobiles, Boolean isAtAll) {
        if (atMobiles == null) return Map.of("isAtAll", isAtAll);
        if (isAtAll == null) return Map.of("atMobiles", atMobiles);
        return Map.of("atMobiles", atMobiles, "isAtAll", isAtAll);
    }

    /**
     * 详见：<a href="https://open.dingtalk.com/document/isvapp/message-type#title-2as-54h-wmc">钉钉开放平台</a>
     * @param content 消息文本
     * @param atMobiles 被@人的手机号
     * @param isAtAll @所有人是true，否则为false
     */
    public record TextMessage(String content, String[] atMobiles, Boolean isAtAll) implements Message {

        public TextMessage(String content) {
            this(content, null, null);
        }

        public TextMessage(String content, String... atMobiles) {
            this(content, atMobiles, null);
        }

        public TextMessage(String content, Boolean isAtAll) {
            this(content, null, isAtAll);
        }

        @Override
        public Map<String, Object> toBody() {
            var text = Map.of("content", content);
            if (atMobiles == null && isAtAll == null) {
                return Map.of("msgtype", "text", "text", text);
            }
            return Map.of("msgtype", "text", "text", text, "at", atBody(atMobiles, isAtAll));
        }
    }

    /**
     * 详见：<a href="https://open.dingtalk.com/document/isvapp/message-type#title-2as-54h-wmc">钉钉开放平台</a>
     * @param title 消息标题
     * @param text 消息内容。如果太长只会部分展示
     * @param messageUrl 点击消息跳转的URL
     * @param picUrl 图片URL
     */
    public record LinkMessage(String title, String text, String messageUrl, String picUrl) implements Message {

        public LinkMessage(String title, String text, String messageUrl) {
            this(title, text, messageUrl, null);
        }

        @Override
        public Map<String, Object> toBody() {
            var link = picUrl == null
                    ? Map.of("title", title, "text", text, "messageUrl", messageUrl)
                    : Map.of("title", title, "text", text, "messageUrl", messageUrl, "picUrl", picUrl);
            return Map.of("msgtype", "link", "link", link);
        }
    }

    /**
     * 详见：<a href="https://open.dingtalk.com/document/isvapp/message-type#title-2as-54h-wmc">钉钉开放平台</a>
     * @param title 首屏会话透出的展示内容
     * @param text Markdown格式的消息内容
     * @param atMobiles 被@人的手机号
     * @param isAtAll @所有人是true，否则为false
     */
    public record MarkdownMessage(String title, String text, String[] atMobiles, Boolean isAtAll) implements Message {

        public MarkdownMessage(String title, String text) {
            this(title, text, null, null);
        }

        public MarkdownMessage(String title, String text, String... atMobiles) {
            this(title, text, atMobiles, null);
        }

        public MarkdownMessage(String title, String text, Boolean isAtAll) {
            this(title, text, null, isAtAll);
        }

        @Override
        public Map<String, Object> toBody() {
            var markdown = Map.of("title", title, "text", text);
            if (atMobiles == null && isAtAll == null) {
                return Map.of("msgtype", "markdown", "markdown", markdown);
            }
            return Map.of("msgtype", "markdown", "markdown", markdown, "at", atBody(atMobiles, isAtAll));
        }
    }

    /**
     * 详见：<a href="https://open.dingtalk.com/document/isvapp/message-type#title-2as-54h-wmc">钉钉开放平台</a>
     * @param title 首屏会话透出的展示内容
     * @param text markdown格式的消息内容
     * @param singleTitle 单个按钮的标题
     * @param singleURL 单个按钮的跳转链接
     * @param btns 按钮
     * @param btnOrientation 按钮排列顺序，0-按钮竖直排列 1-按钮横向排列
     */
    public record ActionCardMessage(String title, String text, String singleTitle, String singleURL, Btns btns, String btnOrientation) implements Message {

        public ActionCardMessage(String title, String text, String singleTitle, String singleURL) {
            this(title, text, singleTitle, singleURL, null, null);
        }

        public ActionCardMessage(String title, String text, Btns btns, String btnOrientation) {
            this(title, text, null, null, btns, btnOrientation);
        }

        @Override
        public Map<String, Object> toBody() {
            var actionCard = HashMap.<String, Object>newHashMap(2 + (singleTitle != null ? 1 : 0)
                    + (singleURL != null ? 1 : 0) + (btns != null ? 1 : 0) + (btnOrientation != null ? 1 : 0));
            actionCard.put("title", title);
            actionCard.put("text", text);
            if (singleTitle != null) actionCard.put("singleTitle", singleTitle);
            if (singleURL != null) actionCard.put("singleURL", singleURL);
            if (btns != null) actionCard.put("btns", btns.toBody());
            if (btnOrientation != null) actionCard.put("btnOrientation", btnOrientation);
            return Map.of("msgtype", "actionCard", "actionCard", actionCard);
        }

        /**
         * @param title 按钮标题
         * @param actionURL 点击按钮触发的URL
         */
        public record Btns(String title, String actionURL) {

            public Map<String, Object> toBody() {
                return Map.of("title", title, "actionURL", actionURL);
            }
        }
    }

}
