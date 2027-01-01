package io.github.dengchen2020.core.ai;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.dengchen2020.core.utils.RestClientUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 向量生成服务，用于将文本转换为向量
 * @author xiaochen
 */
public class EmbeddingService {

    private final String endpoint;
    private final String model;
    private final String authorization;

    public EmbeddingService(String baseUrl, String model, String apiKey) {
        this.endpoint = baseUrl + "/embeddings";
        this.model = model;
        this.authorization = StringUtils.hasText(apiKey) ? "Bearer " + apiKey : null;
    }

    /**
     * 单条文本转向量
     */
    public float[] embed(String text) {
        return toVector(embedForResponse(text).get("data").get(0).withArrayProperty("embedding"));
    }

    /**
     * 批量转向量
     */
    public List<float[]> embed(List<String> texts) {
        var vectors = new ArrayList<float[]>(texts.size());
        for (var item : embedForResponse(texts).get("data")) {
            vectors.add(toVector(item.withArrayProperty("embedding")));
        }
        return vectors;
    }

    /**
     * 单条文本转向量，返回完整的响应
     */
    public ObjectNode embedForResponse(String text) {
        return request(Map.of("model", model, "input", text));
    }

    /**
     * 批量文本转向量，返回完整的响应
     */
    public ObjectNode embedForResponse(List<String> texts) {
        return request(Map.of("model", model, "input", texts));
    }

    private ObjectNode request(Map<String, Object> body) {
        var spec = RestClientUtils.post()
                .uri(endpoint)
                .contentType(MediaType.APPLICATION_JSON);
        if (authorization != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        var response = spec.body(body).retrieve().body(ObjectNode.class);
        if (response == null || !response.has("data") || response.get("data").isEmpty()) {
            throw new IllegalStateException("embedding 响应为空: " + response);
        }
        return response;
    }

    private static float[] toVector(ArrayNode embedding) {
        var vector = new float[embedding.size()];
        for (int i = 0; i < vector.length; i++) {
            vector[i] = (float) embedding.get(i).asDouble();
        }
        return vector;
    }
}