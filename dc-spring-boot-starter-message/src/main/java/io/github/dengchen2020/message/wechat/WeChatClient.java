package io.github.dengchen2020.message.wechat;

import io.github.dengchen2020.core.utils.Base64Utils;
import io.github.dengchen2020.core.utils.RestClientUtils;
import io.github.dengchen2020.core.utils.digest.DigestUtils;
import org.jspecify.annotations.NullMarked;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.VirtualThreadTaskExecutor;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMapAdapter;
import org.springframework.util.StringUtils;
import tools.jackson.databind.node.ObjectNode;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

import static io.github.dengchen2020.core.utils.EmptyConstant.EMPTY_STRING_ARRAY;

/**
 * 微信消息客户端
 * @author xiaochen
 * @since 2025/4/7
 */
public class WeChatClient {

    private static final Logger log = LoggerFactory.getLogger(WeChatClient.class);

    private final AsyncTaskExecutor executor;

    private static final AsyncTaskExecutor defaultExecutor = new VirtualThreadTaskExecutor("wechat-");

    private final String webhook;

    public WeChatClient(String webhook) {
        this(webhook, defaultExecutor);
    }

    public WeChatClient(String webhook, AsyncTaskExecutor executor) {
        this.webhook = webhook;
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
     * @param message 消息
     * @param webhook 地址
     */
    @NullMarked
    public CompletableFuture<Boolean> send(Message message, String webhook) {
        if (!StringUtils.hasText(webhook)) {
            log.warn("未配置微信webhook");
            return CompletableFuture.completedFuture(false);
        }
        return executor.submitCompletable(() -> {
            Map<String, Object> body = Map.of();
            try {
                body = message.toBody();
                var res = RestClientUtils.post().uri(webhook).contentType(MediaType.APPLICATION_JSON)
                        .body(body).retrieve().body(ObjectNode.class);
                if (res != null && res.get("errcode").asInt() != 0) {
                    log.error("微信机器人发送信息失败，参数：{}，webhook：{}，响应信息：{}", body, webhook, res);
                    return false;
                }
            } catch (Exception e) {
                log.error("微信机器人发送信息失败，参数：{}，webhook：{}，异常信息：", body, webhook, e);
                return false;
            }
            return true;
        });
    }

    /**
     * 上传文件
     * @param resource 文件资源
     * @param type 类型，例如：file,voice
     * @param key webhook中的key
     */
    @NullMarked
    public @Nullable String upload(Resource resource, String type, String key) {
        var form = new MultiValueMapAdapter<>(Map.of("media", List.of(resource)));
        var res = RestClientUtils.post().uri("https://qyapi.weixin.qq.com/cgi-bin/webhook/upload_media?key=" + key + "&type=" + type)
                .contentType(MediaType.MULTIPART_FORM_DATA)
                .body(form).retrieve().requiredBody(ObjectNode.class);
        if (res.get("errcode").asInt() != 0) {
            log.error("微信机器人上传文件失败：{}", res);
            return null;
        }
        return res.get("media_id").asString();
    }

    public sealed interface Message {
        /**
         * 转换为请求体
         */
        Map<String, Object> toBody();
    }

    /**
     * 详见：<a href="https://developer.work.weixin.qq.com/document/path/91770#%E6%96%87%E6%9C%AC%E7%B1%BB%E5%9E%8B">文本类型</a>
     * @param content 文本内容，最长不超过2048个字节，必须是utf8编码
     * @param mentioned_mobile_list 手机号列表，提醒手机号对应的群成员(@某个成员)，@all表示提醒所有人
     */
    public record TextMessage(String content, String... mentioned_mobile_list) implements Message {

        public TextMessage(String content, boolean atAll) {
            this(content, atAll ? new String[]{"@all"} : EMPTY_STRING_ARRAY);
        }

        @Override
        public Map<String, Object> toBody() {
            return Map.of("msgtype", "text", "text",
                    Map.of("content", content, "mentioned_mobile_list", mentioned_mobile_list));
        }
    }

    /**
     * 详见：<a href="https://developer.work.weixin.qq.com/document/path/91770#markdown%E7%B1%BB%E5%9E%8B">markdown类型</a>
     * @param content markdown内容，最长不超过4096个字节，必须是utf8编码
     */
    public record MarkdownMessage(String content) implements Message {

        @Override
        public Map<String, Object> toBody() {
            return Map.of("msgtype", "markdown", "markdown", Map.of("content", content));
        }
    }

    /**
     * 详见：<a href="https://developer.work.weixin.qq.com/document/path/91770#%E5%9B%BE%E7%89%87%E7%B1%BB%E5%9E%8B">图片类型</a>
     * @param base64 图片内容的base64编码
     * @param md5 图片内容（base64编码前）的md5值
     */
    public record ImageMessage(String base64, String md5) implements Message {

        public ImageMessage(byte[] imageData) {
            this(Base64Utils.encodeToString(imageData), DigestUtils.md5Hex(imageData));
        }

        @Override
        public Map<String, Object> toBody() {
            return Map.of("msgtype", "image", "image", Map.of("base64", base64, "md5", md5));
        }
    }

    /**
     * 详见：<a href="https://developer.work.weixin.qq.com/document/path/91770#%E5%9B%BE%E6%96%87%E7%B1%BB%E5%9E%8B">图文类型</a>
     * @param articles 图文消息，一个图文消息支持1到8条图文
     * @param title 标题，不超过128个字节，超过会自动截断
     * @param url 点击后跳转的链接
     * @param description 描述，不超过512个字节，超过会自动截断
     * @param picurl 图文消息的图片链接，支持JPG、PNG格式，较好的效果为大图 1068*455，小图150*150
     */
    public record NewsMessage(String articles, String title, String url, String description, String picurl) implements Message {

        public NewsMessage(String articles, String title, String url) {
            this(articles, title, url, null, null);
        }

        @Override
        public Map<String, Object> toBody() {
            var news = HashMap.<String, Object>newHashMap(3 + (description != null ? 1 : 0) + (picurl != null ? 1 : 0));
            news.put("articles", articles);
            news.put("title", title);
            news.put("url", url);
            if (description != null) news.put("description", description);
            if (picurl != null) news.put("picurl", picurl);
            return Map.of("msgtype", "news", "news", news);
        }
    }

    /**
     * 详见：<a href="https://developer.work.weixin.qq.com/document/path/91770#%E6%96%87%E4%BB%B6%E7%B1%BB%E5%9E%8B">文件类型</a>
     * @param media_id 文件id，通过{@link WeChatClient#upload(Resource, String, String)}上传后获取
     */
    public record FileMessage(String media_id) implements Message {

        @Override
        public Map<String, Object> toBody() {
            return Map.of("msgtype", "file", "file", Map.of("media_id", media_id));
        }
    }

    /**
     * 详见：<a href="https://developer.work.weixin.qq.com/document/path/91770#%E8%AF%AD%E9%9F%B3%E7%B1%BB%E5%9E%8B">语音类型</a>
     * @param media_id 语音文件id，通过{@link WeChatClient#upload(Resource, String, String)}上传后获取
     */
    public record VoiceMessage(String media_id) implements Message {

        @Override
        public Map<String, Object> toBody() {
            return Map.of("msgtype", "voice", "voice", Map.of("media_id", media_id));
        }
    }

    /**
     * 详见：<a href="https://developer.work.weixin.qq.com/document/path/91770#%E6%96%87%E6%9C%AC%E9%80%9A%E7%9F%A5%E6%A8%A1%E7%89%88%E5%8D%A1%E7%89%87">文本通知模版卡片</a>
     * @param card_type 卡片类型
     * @param main_title 模版卡片的主要内容，包括一级标题和标题辅助信息
     * @param card_action 整体卡片的点击跳转事件，text_notice模版卡片中该字段为必填项
     */
    public record TemplateCardMessage(String card_type, MainTitle main_title, CardAction card_action) implements Message {

        @Override
        public Map<String, Object> toBody() {
            return Map.of("msgtype", "template_card", "template_card",
                    Map.of("card_type", card_type, "main_title", main_title.toBody(), "card_action", card_action.toBody()));
        }

        /**
         * @param title 一级标题，建议不超过26个字。模版卡片主要内容的一级标题main_title.title和二级普通文本sub_title_text必须有一项填写
         * @param desc 标题辅助信息，建议不超过30个字
         */
        public record MainTitle(String title, String desc) {

            public MainTitle(String title) {
                this(title, null);
            }

            public Map<String, Object> toBody() {
                return desc == null ? Map.of("title", title) : Map.of("title", title, "desc", desc);
            }
        }

        /**
         * @param type 卡片跳转类型，1 代表跳转url，2 代表打开小程序。text_notice模版卡片中该字段取值范围为[1,2]
         * @param url 跳转事件的url，card_action.type是1时必填
         * @param appid 跳转事件的小程序的appid，card_action.type是2时必填
         * @param pagepath 跳转事件的小程序的pagepath，card_action.type是2时选填
         */
        public record CardAction(Integer type, String url, String appid, String pagepath) {

            public CardAction(String url) {
                this(1, url, null, null);
            }

            public CardAction(String appid, String pagepath) {
                this(2, null, appid, pagepath);
            }

            public Map<String, Object> toBody() {
                var body = HashMap.<String, Object>newHashMap((type != null ? 1 : 0) + (url != null ? 1 : 0)
                        + (appid != null ? 1 : 0) + (pagepath != null ? 1 : 0));
                if (type != null) body.put("type", type);
                if (url != null) body.put("url", url);
                if (appid != null) body.put("appid", appid);
                if (pagepath != null) body.put("pagepath", pagepath);
                return body;
            }
        }
    }

}
