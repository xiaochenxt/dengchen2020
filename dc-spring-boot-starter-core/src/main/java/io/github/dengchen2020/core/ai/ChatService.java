package io.github.dengchen2020.core.ai;

import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.dengchen2020.core.utils.JsonUtils;
import io.github.dengchen2020.core.utils.RestClientUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * 聊天服务，用于生成对话回复
 * @author xiaochen
 */
public class ChatService {

    private final RestClient restClient;
    private final String endpoint;
    private final String model;
    private final String authorization;

    public ChatService(String baseUrl, String model, String apiKey) {
        this(baseUrl, model, apiKey, RestClientUtils.create(Duration.ofSeconds(120)));
    }

    public ChatService(String baseUrl, String model, String apiKey, RestClient restClient) {
        this.endpoint = baseUrl + "/chat/completions";
        this.model = model;
        this.authorization = StringUtils.hasText(apiKey) ? "Bearer " + apiKey : null;
        this.restClient = restClient;
    }

    /**
     * 发送单条用户消息，返回回复文本
     * @param content 用户消息内容
     */
    public String chat(String content) {
        var body = Map.of("model", model, "messages", List.of(new Message.User(content).toBody()));
        return parseContent(request(body));
    }

    /**
     * 发送带图片的单条用户消息，返回回复文本
     * @param content 用户消息内容
     * @param images 图片URL或data URL列表
     */
    public String chat(String content, List<String> images) {
        var body = Map.of("model", model, "messages", List.of(new Message.User(content, images).toBody()));
        return parseContent(request(body));
    }

    /**
     * 发送多轮消息，返回回复文本
     * @param messages 消息列表
     */
    public String chat(List<Message> messages) {
        return parseContent(chatForResponse(messages));
    }

    /**
     * 发送多轮消息，返回完整的响应
     * @param messages 消息列表
     */
    public ObjectNode chatForResponse(List<Message> messages) {
        return request(Map.of("model", model, "messages", messageBodies(messages)));
    }

    /**
     * 流式发送单条用户消息，每收到一段回复文本回调一次
     * @param content 用户消息内容
     * @param onText 回复文本片段回调
     */
    public void chatStream(String content, Consumer<String> onText) {
        var body = Map.of("model", model, "messages", List.of(new Message.User(content).toBody()), "stream", true);
        stream(body, onText);
    }

    /**
     * 流式发送带图片的单条用户消息，每收到一段回复文本回调一次
     * @param content 用户消息内容
     * @param images 图片URL或data URL列表
     * @param onText 回复文本片段回调
     */
    public void chatStream(String content, List<String> images, Consumer<String> onText) {
        var body = Map.of("model", model, "messages", List.of(new Message.User(content, images).toBody()), "stream", true);
        stream(body, onText);
    }

    /**
     * 流式发送多轮消息，每收到一段回复文本回调一次
     * @param messages 消息列表
     * @param onText 回复文本片段回调
     */
    public void chatStream(List<Message> messages, Consumer<String> onText) {
        stream(Map.of("model", model, "messages", messageBodies(messages), "stream", true), onText);
    }

    private static List<Map<String, Object>> messageBodies(List<Message> messages) {
        var messageBodies = new ArrayList<Map<String, Object>>(messages.size());
        for (var message : messages) {
            messageBodies.add(message.toBody());
        }
        return messageBodies;
    }

    private ObjectNode request(Map<String, Object> body) {
        var spec = restClient.post()
                .uri(endpoint)
                .contentType(MediaType.APPLICATION_JSON);
        if (authorization != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        var response = spec.body(body).retrieve().body(ObjectNode.class);
        if (response == null || !response.has("choices") || response.get("choices").isEmpty()) {
            throw new IllegalStateException("chat 响应为空: " + response);
        }
        return response;
    }

    private static String parseContent(ObjectNode response) {
        return response.get("choices").get(0).get("message").get("content").asText();
    }

    private static String ssePayload(String line) {
        var start = 5;
        var end = line.length();
        while (start < end && line.charAt(start) <= ' ') {
            start++;
        }
        while (end > start && line.charAt(end - 1) <= ' ') {
            end--;
        }
        return line.substring(start, end);
    }

    private void stream(Map<String, Object> body, Consumer<String> onText) {
        var spec = restClient.post()
                .uri(endpoint)
                .contentType(MediaType.APPLICATION_JSON);
        if (authorization != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        spec.body(body).exchange((_, response) -> {
            if (!response.getStatusCode().is2xxSuccessful()) {
                throw new RestClientResponseException("chat 流式响应失败", response.getStatusCode(), response.getStatusText(),
                        response.getHeaders(), response.getBody().readAllBytes(), StandardCharsets.UTF_8);
            }
            try (var reader = new BufferedReader(new InputStreamReader(response.getBody(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (!line.startsWith("data:")) {
                        continue;
                    }
                    var payload = ssePayload(line);
                    if ("[DONE]".equals(payload)) {
                        break;
                    }
                    if (payload.isEmpty()) {
                        continue;
                    }
                    var chunk = JsonUtils.readTree(payload);
                    var errorNode = chunk.get("error");
                    if (errorNode != null && !errorNode.isNull()) {
                        throw new IllegalStateException("chat 流式响应错误: " + errorNode);
                    }
                    var choices = chunk.get("choices");
                    if (choices == null || choices.isEmpty()) {
                        continue;
                    }
                    var delta = choices.get(0).get("delta");
                    if (delta == null || delta.isNull()) {
                        continue;
                    }
                    var contentNode = delta.get("content");
                    if (contentNode == null || contentNode.isNull()) {
                        continue;
                    }
                    var content = contentNode.asText();
                    if (!content.isEmpty()) {
                        onText.accept(content);
                    }
                }
            }
            return null;
        });
    }

    /**
     * 对话消息
     */
    public sealed interface Message {

        /**
         * 转换为请求中的消息对象
         */
        Map<String, Object> toBody();

        /**
         * 系统消息
         * @param content 消息内容
         */
        record System(String content) implements Message {

            @Override
            public Map<String, Object> toBody() {
                return Map.of("role", "system", "content", content);
            }
        }

        /**
         * 用户消息
         * @param content 消息内容
         * @param images 图片URL或data URL列表
         */
        record User(String content, List<String> images) implements Message {

            public User(String content) {
                this(content, List.of());
            }

            public User {
                images = images == null ? List.of() : images;
            }

            @Override
            public Map<String, Object> toBody() {
                if (images.isEmpty()) {
                    return Map.of("role", "user", "content", content);
                }
                var hasText = content != null && !content.isEmpty();
                var parts = new ArrayList<Map<String, Object>>(images.size() + (hasText ? 1 : 0));
                if (hasText) {
                    parts.add(Map.of("type", "text", "text", content));
                }
                for (var image : images) {
                    parts.add(Map.of("type", "image_url", "image_url", Map.of("url", image)));
                }
                return Map.of("role", "user", "content", parts);
            }
        }

        /**
         * 助手消息
         * @param content 消息内容
         */
        record Assistant(String content) implements Message {

            @Override
            public Map<String, Object> toBody() {
                return Map.of("role", "assistant", "content", content);
            }
        }
    }
}
