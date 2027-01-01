package io.github.dengchen2020.message.feishu;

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

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * 飞书消息客户端
 * @author xiaochen
 * @since 2023/7/4
 */
public class FeiShuClient {

    private static final Logger log = LoggerFactory.getLogger(FeiShuClient.class);

    private final AsyncTaskExecutor executor;

    private static final AsyncTaskExecutor defaultExecutor = new VirtualThreadTaskExecutor("feiShu-");

    private final String webhook;

    @Nullable
    private final String secret;

    public FeiShuClient(String webhook) {
        this(webhook, null, defaultExecutor);
    }

    public FeiShuClient(String webhook,@Nullable String secret) {
        this(webhook, secret, defaultExecutor);
    }

    public FeiShuClient(String webhook,@Nullable String secret, AsyncTaskExecutor executor) {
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
     * @param webhook webhook地址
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
            log.warn("未配置飞书webhook");
            return CompletableFuture.completedFuture(false);
        }
        return executor.submitCompletable(() -> {
            Map<String, Object> body = Map.of();
            try {
                body = message.toBody(secret);
                var res = RestClientUtils.post().uri(webhook)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body).retrieve().body(ObjectNode.class);
                if (res != null && res.get("code").asInt() != 0) {
                    log.error("飞书机器人发送信息失败，参数：{}，webhook：{}，响应信息：{}", body, webhook, res);
                    return false;
                }
            } catch (Exception e) {
                log.error("飞书机器人发送信息失败，参数：{}，webhook：{}，异常信息：", body, webhook, e);
                return false;
            }
            return true;
        });
    }

    public sealed interface Message {
        /**
         * 转换为请求体，secret 非空时追加 timestamp 和 sign
         */
        Map<String, Object> toBody(@Nullable String secret);
    }

    private static Map<String, Object> body(String msgType, Map<String, Object> content, @Nullable String secret) {
        if (!StringUtils.hasText(secret)) {
            return Map.of("msg_type", msgType, "content", content);
        }
        var timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        var body = HashMap.<String, Object>newHashMap(4);
        body.put("msg_type", msgType);
        body.put("content", content);
        body.put("timestamp", timestamp);
        body.put("sign", Base64.getEncoder().encodeToString(HMACUtils.sha256("", timestamp + "\n" + secret)));
        return body;
    }

    /**
     * 详见：<a href="https://open.feishu.cn/document/client-docs/bot-v3/add-custom-bot#756b882f">自定义机器人使用指南</a>
     * @param text 消息文本
     */
    public record TextMessage(String text) implements Message {

        @Override
        public Map<String, Object> toBody(@Nullable String secret) {
            return body("text", Map.of("text", text), secret);
        }

        public TextMessage addAt(String... userId) {
            var builder = new StringBuilder(text == null ? 0 : text.length());
            builder.append(text);
            for (String s : userId) {
                builder.append(" <at user_id=\"").append(s).append("\">").append(s).append("</at>");
            }
            return new TextMessage(builder.toString());
        }

        public TextMessage addAtAll() {
            return new TextMessage(this.text + "<at user_id=\"all\">所有人</at>");
        }
    }

    /**
     * 详见：<a href="https://open.feishu.cn/document/client-docs/bot-v3/add-custom-bot#756b882f">自定义机器人使用指南</a>
     * @param post 富文本消息
     */
    public record PostMessage(Post post) implements Message {

        @Override
        public Map<String, Object> toBody(@Nullable String secret) {
            return body("post", Map.of("post", post.toBody()), secret);
        }

        /**
         * @param zh_cn 中文内容
         * @param en_us 英文内容
         */
        public record Post(Zh_cn zh_cn, En_us en_us) {

            public Post(Zh_cn zh_cn) {
                this(zh_cn, null);
            }

            public Post(En_us en_us) {
                this(null, en_us);
            }

            public Map<String, Object> toBody() {
                if (en_us == null) return Map.of("zh_cn", zh_cn.toBody());
                if (zh_cn == null) return Map.of("en_us", en_us.toBody());
                return Map.of("zh_cn", zh_cn.toBody(), "en_us", en_us.toBody());
            }

            /**
             * @param title 标题
             * @param content 内容行列表
             */
            public record Zh_cn(String title, List<List<Map<String, Object>>> content) {

                public Zh_cn {
                    content = content == null ? new ArrayList<>() : content;
                }

                public Zh_cn() {
                    this(null, new ArrayList<>());
                }

                public Zh_cn(String title) {
                    this(title, new ArrayList<>());
                }

                public List<Map<String, Object>> createNode() {
                    return new ArrayList<>(1);
                }

                public void addNode(List<Map<String, Object>> node) {
                    content.add(node);
                }

                public Zh_cn addText(String text, Boolean un_escape) {
                    var node = createNode();
                    addText(node, text, un_escape);
                    addNode(node);
                    return this;
                }

                public Zh_cn addText(List<Map<String, Object>> node, String text, boolean un_escape) {
                    node.add(text == null
                            ? Map.of("tag", "text", "unescape", un_escape)
                            : Map.of("tag", "text", "text", text, "unescape", un_escape));
                    return this;
                }

                public Zh_cn addA(String text, String href) {
                    var node = createNode();
                    addA(node, text, href);
                    addNode(node);
                    return this;
                }

                public Zh_cn addA(List<Map<String, Object>> node, String text, String href) {
                    var item = HashMap.<String, Object>newHashMap(1 + (text != null ? 1 : 0) + (href != null ? 1 : 0));
                    item.put("tag", "a");
                    if (text != null) item.put("text", text);
                    if (href != null) item.put("href", href);
                    node.add(item);
                    return this;
                }

                public Zh_cn addAt(String user_id) {
                    var node = createNode();
                    addAt(node, user_id);
                    addNode(node);
                    return this;
                }

                public Zh_cn addAtAll() {
                    addAt("all");
                    return this;
                }

                public Zh_cn addAt(List<Map<String, Object>> arrayNode, String user_id) {
                    arrayNode.add(user_id == null ? Map.of("tag", "at") : Map.of("tag", "at", "user_id", user_id));
                    return this;
                }

                public Map<String, Object> toBody() {
                    return title == null ? Map.of("content", content) : Map.of("title", title, "content", content);
                }
            }

            /**
             * @param title 标题
             * @param content 内容行列表
             */
            public record En_us(String title, List<List<Map<String, Object>>> content) {

                public En_us {
                    content = content == null ? new ArrayList<>() : content;
                }

                public En_us() {
                    this(null, new ArrayList<>());
                }

                public En_us(String title) {
                    this(title, new ArrayList<>());
                }

                public List<Map<String, Object>> createNode() {
                    return new ArrayList<>(1);
                }

                public void addNode(List<Map<String, Object>> node) {
                    content.add(node);
                }

                public En_us addText(String text, Boolean un_escape) {
                    var node = createNode();
                    addText(node, text, un_escape);
                    addNode(node);
                    return this;
                }

                public En_us addText(List<Map<String, Object>> node, String text, boolean un_escape) {
                    node.add(text == null
                            ? Map.of("tag", "text", "unescape", un_escape)
                            : Map.of("tag", "text", "text", text, "unescape", un_escape));
                    return this;
                }

                public En_us addA(String text, String href) {
                    var node = createNode();
                    addA(node, text, href);
                    addNode(node);
                    return this;
                }

                public En_us addA(List<Map<String, Object>> node, String text, String href) {
                    var item = HashMap.<String, Object>newHashMap(1 + (text != null ? 1 : 0) + (href != null ? 1 : 0));
                    item.put("tag", "a");
                    if (text != null) item.put("text", text);
                    if (href != null) item.put("href", href);
                    node.add(item);
                    return this;
                }

                public En_us addAt(String user_id) {
                    var node = createNode();
                    addAt(node, user_id);
                    addNode(node);
                    return this;
                }

                public En_us addAtAll() {
                    addAt("all");
                    return this;
                }

                public En_us addAt(List<Map<String, Object>> arrayNode, String user_id) {
                    arrayNode.add(user_id == null ? Map.of("tag", "at") : Map.of("tag", "at", "user_id", user_id));
                    return this;
                }

                public Map<String, Object> toBody() {
                    return title == null ? Map.of("content", content) : Map.of("title", title, "content", content);
                }
            }
        }
    }

}
