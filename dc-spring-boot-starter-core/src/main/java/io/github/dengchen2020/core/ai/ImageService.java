package io.github.dengchen2020.core.ai;

import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.dengchen2020.core.utils.RestClientUtils;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.MultiValueMap;
import org.springframework.util.MultiValueMapAdapter;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 图片生成服务，用于根据文本生成图片
 * @author xiaochen
 */
public class ImageService {

    private final RestClient restClient;
    private final String generationsEndpoint;
    private final String editsEndpoint;
    private final String variationsEndpoint;
    private final String model;
    private final String authorization;

    public ImageService(String baseUrl, String model, String apiKey) {
        this(baseUrl, model, apiKey, RestClientUtils.create(Duration.ofSeconds(60)));
    }

    public ImageService(String baseUrl, String model, String apiKey, RestClient restClient) {
        this.generationsEndpoint = baseUrl + "/images/generations";
        this.editsEndpoint = baseUrl + "/images/edits";
        this.variationsEndpoint = baseUrl + "/images/variations";
        this.model = model;
        this.authorization = StringUtils.hasText(apiKey) ? "Bearer " + apiKey : null;
        this.restClient = restClient;
    }

    /**
     * 生成图片，返回生成结果列表
     * @param prompt 图片描述文本
     */
    public List<ImageResult> generate(String prompt) {
        return parseImages(generateForResponse(prompt));
    }

    /**
     * 生成图片，返回生成结果列表
     * @param prompt 图片描述文本
     * @param options 可选参数
     */
    public List<ImageResult> generate(String prompt, Options options) {
        return parseImages(generateForResponse(prompt, options));
    }

    /**
     * 生成图片，返回完整的响应
     * @param prompt 图片描述文本
     */
    public ObjectNode generateForResponse(String prompt) {
        return requestJson(generationsEndpoint, Map.of("model", model, "prompt", prompt));
    }

    /**
     * 生成图片，返回完整的响应
     * @param prompt 图片描述文本
     * @param options 可选参数
     */
    public ObjectNode generateForResponse(String prompt, Options options) {
        if (options == null) {
            return generateForResponse(prompt);
        }
        var body = HashMap.<String, Object>newHashMap(2 + options.generationOptionCount());
        body.put("model", model);
        body.put("prompt", prompt);
        options.putGenerationOptions(body);
        return requestJson(generationsEndpoint, body);
    }

    /**
     * 编辑图片，返回编辑结果列表
     * @param prompt 编辑要求说明
     * @param image 原图内容
     */
    public List<ImageResult> edit(String prompt, byte[] image) {
        return parseImages(editForResponse(prompt, image));
    }

    /**
     * 编辑图片，返回编辑结果列表
     * @param prompt 编辑要求说明
     * @param image 原图内容
     * @param options 可选参数
     */
    public List<ImageResult> edit(String prompt, byte[] image, Options options) {
        return parseImages(editForResponse(prompt, image, options));
    }

    /**
     * 编辑图片，返回完整的响应
     * @param prompt 编辑要求说明
     * @param image 原图内容
     */
    public ObjectNode editForResponse(String prompt, byte[] image) {
        var body = new MultiValueMapAdapter<>(Map.of(
                "model", List.of(model),
                "prompt", List.of(prompt),
                "image", List.of(imageResource(image, "image.png"))));
        return requestMultipart(editsEndpoint, body);
    }

    /**
     * 编辑图片，返回完整的响应
     * @param prompt 编辑要求说明
     * @param image 原图内容
     * @param options 可选参数
     */
    public ObjectNode editForResponse(String prompt, byte[] image, Options options) {
        if (options == null) {
            return editForResponse(prompt, image);
        }
        var body = HashMap.<String, List<Object>>newHashMap(3 + (options.mask != null ? 1 : 0) + options.editOptionCount());
        body.put("model", List.of(model));
        body.put("prompt", List.of(prompt));
        body.put("image", List.of(imageResource(image, "image.png")));
        if (options.mask != null) {
            body.put("mask", List.of(imageResource(options.mask, "mask.png")));
        }
        options.putEditOptions(body);
        return requestMultipart(editsEndpoint, new MultiValueMapAdapter<>(body));
    }

    /**
     * 生成图片变体，返回生成结果列表
     * @param image 原图内容
     */
    public List<ImageResult> variation(byte[] image) {
        return parseImages(variationForResponse(image));
    }

    /**
     * 生成图片变体，返回生成结果列表
     * @param image 原图内容
     * @param options 可选参数
     */
    public List<ImageResult> variation(byte[] image, Options options) {
        return parseImages(variationForResponse(image, options));
    }

    /**
     * 生成图片变体，返回完整的响应
     * @param image 原图内容
     */
    public ObjectNode variationForResponse(byte[] image) {
        var body = new MultiValueMapAdapter<>(Map.of(
                "model", List.of(model),
                "image", List.of(imageResource(image, "image.png"))));
        return requestMultipart(variationsEndpoint, body);
    }

    /**
     * 生成图片变体，返回完整的响应
     * @param image 原图内容
     * @param options 可选参数
     */
    public ObjectNode variationForResponse(byte[] image, Options options) {
        if (options == null) {
            return variationForResponse(image);
        }
        var body = HashMap.<String, List<Object>>newHashMap(2 + options.variationOptionCount());
        body.put("model", List.of(model));
        body.put("image", List.of(imageResource(image, "image.png")));
        options.putVariationOptions(body);
        return requestMultipart(variationsEndpoint, new MultiValueMapAdapter<>(body));
    }

    private ObjectNode requestJson(String endpoint, Map<String, Object> body) {
        var spec = restClient.post()
                .uri(endpoint)
                .contentType(MediaType.APPLICATION_JSON);
        if (authorization != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return check(spec.body(body).retrieve().body(ObjectNode.class));
    }

    private ObjectNode requestMultipart(String endpoint, MultiValueMap<String, Object> body) {
        var spec = restClient.post()
                .uri(endpoint)
                .contentType(MediaType.MULTIPART_FORM_DATA);
        if (authorization != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        return check(spec.body(body).retrieve().body(ObjectNode.class));
    }

    private static ObjectNode check(ObjectNode response) {
        if (response == null || !response.has("data") || response.get("data").isEmpty()) {
            throw new IllegalStateException("image 响应为空: " + response);
        }
        return response;
    }

    private static List<ImageResult> parseImages(ObjectNode response) {
        var data = response.get("data");
        var images = new ArrayList<ImageResult>(data.size());
        for (var item : data) {
            var urlNode = item.get("url");
            var b64Node = item.get("b64_json");
            images.add(new ImageResult(
                    urlNode == null || urlNode.isNull() ? null : urlNode.asText(),
                    b64Node == null || b64Node.isNull() ? null : b64Node.asText()));
        }
        return images;
    }

    private static Resource imageResource(byte[] image, String filename) {
        return new ByteArrayResource(image) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
    }

    /**
     * 图片生成可选参数，未设置的字段不发送
     */
    public static final class Options {

        private Integer n;
        private String size;
        private String quality;
        private String style;
        private String responseFormat;
        private String outputFormat;
        private Integer outputCompression;
        private String background;
        private String moderation;
        private String inputFidelity;
        private String user;
        private byte[] mask;

        /**
         * 生成数量
         */
        public Options n(int n) {
            this.n = n;
            return this;
        }

        /**
         * 图片尺寸，如 1024x1024
         */
        public Options size(String size) {
            this.size = size;
            return this;
        }

        /**
         * 图片质量，如 low、medium、high、standard、hd
         */
        public Options quality(String quality) {
            this.quality = quality;
            return this;
        }

        /**
         * 图片风格，如 vivid、natural（仅部分模型支持）
         */
        public Options style(String style) {
            this.style = style;
            return this;
        }

        /**
         * 响应格式，url 或 b64_json
         */
        public Options responseFormat(String responseFormat) {
            this.responseFormat = responseFormat;
            return this;
        }

        /**
         * 输出格式，如 png、jpeg、webp（仅部分模型支持）
         */
        public Options outputFormat(String outputFormat) {
            this.outputFormat = outputFormat;
            return this;
        }

        /**
         * 输出压缩率 0~100（仅部分模型支持）
         */
        public Options outputCompression(int outputCompression) {
            this.outputCompression = outputCompression;
            return this;
        }

        /**
         * 背景，transparent、opaque 或 auto（仅部分模型支持）
         */
        public Options background(String background) {
            this.background = background;
            return this;
        }

        /**
         * 审核级别，auto 或 low（仅部分模型支持）
         */
        public Options moderation(String moderation) {
            this.moderation = moderation;
            return this;
        }

        /**
         * 输入保真度，low 或 high（仅编辑图片时有效）
         */
        public Options inputFidelity(String inputFidelity) {
            this.inputFidelity = inputFidelity;
            return this;
        }

        /**
         * 用户标识
         */
        public Options user(String user) {
            this.user = user;
            return this;
        }

        /**
         * 蒙版图片内容（仅编辑图片时有效）
         */
        public Options mask(byte[] mask) {
            this.mask = mask;
            return this;
        }

        private int baseOptionCount() {
            return (n != null ? 1 : 0) + (size != null ? 1 : 0) + (quality != null ? 1 : 0)
                    + (responseFormat != null ? 1 : 0) + (outputFormat != null ? 1 : 0) + (outputCompression != null ? 1 : 0)
                    + (background != null ? 1 : 0) + (user != null ? 1 : 0);
        }

        private int generationOptionCount() {
            return baseOptionCount() + (style != null ? 1 : 0) + (moderation != null ? 1 : 0);
        }

        private void putGenerationOptions(Map<String, Object> body) {
            if (n != null) body.put("n", n);
            if (size != null) body.put("size", size);
            if (quality != null) body.put("quality", quality);
            if (style != null) body.put("style", style);
            if (responseFormat != null) body.put("response_format", responseFormat);
            if (outputFormat != null) body.put("output_format", outputFormat);
            if (outputCompression != null) body.put("output_compression", outputCompression);
            if (background != null) body.put("background", background);
            if (moderation != null) body.put("moderation", moderation);
            if (user != null) body.put("user", user);
        }

        private int editOptionCount() {
            return baseOptionCount() + (inputFidelity != null ? 1 : 0);
        }

        private void putEditOptions(Map<String, List<Object>> body) {
            if (n != null) body.put("n", List.of(Integer.toString(n)));
            if (size != null) body.put("size", List.of(size));
            if (quality != null) body.put("quality", List.of(quality));
            if (responseFormat != null) body.put("response_format", List.of(responseFormat));
            if (outputFormat != null) body.put("output_format", List.of(outputFormat));
            if (outputCompression != null) body.put("output_compression", List.of(Integer.toString(outputCompression)));
            if (background != null) body.put("background", List.of(background));
            if (inputFidelity != null) body.put("input_fidelity", List.of(inputFidelity));
            if (user != null) body.put("user", List.of(user));
        }

        private int variationOptionCount() {
            return (n != null ? 1 : 0) + (size != null ? 1 : 0) + (responseFormat != null ? 1 : 0) + (user != null ? 1 : 0);
        }

        private void putVariationOptions(Map<String, List<Object>> body) {
            if (n != null) body.put("n", List.of(Integer.toString(n)));
            if (size != null) body.put("size", List.of(size));
            if (responseFormat != null) body.put("response_format", List.of(responseFormat));
            if (user != null) body.put("user", List.of(user));
        }
    }

    /**
     * 图片生成结果
     * @param url 图片URL（接口返回url时非空）
     * @param b64Json 图片base64数据（接口返回b64_json时非空）
     */
    public record ImageResult(String url, String b64Json) {
    }
}
