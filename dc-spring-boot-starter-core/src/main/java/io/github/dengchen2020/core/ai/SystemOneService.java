package io.github.dengchen2020.core.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.dengchen2020.core.utils.RestClientUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * System One 决策服务，用于对文本、图片、音频、视频输入回答判断、选择、打分问题
 * @author xiaochen
 */
public class SystemOneService {

    private static final String DEFAULT_QUESTION_NAME = "question";

    private final String endpoint;
    private final String model;
    private final String authorization;

    public SystemOneService(String baseUrl, String model, String apiKey) {
        this.endpoint = baseUrl + "/systemone";
        this.model = model;
        this.authorization = StringUtils.hasText(apiKey) ? "Bearer " + apiKey : null;
    }

    /**
     * 判断条件是否成立，返回成立概率（0~1）
     * @param state 待分析的状态文本
     * @param instructions 判断条件说明
     */
    public double probability(String state, String instructions) {
        return probability(state, instructions, null);
    }

    /**
     * 判断条件是否成立，返回成立概率（0~1）
     * @param state 待分析的状态文本
     * @param instructions 判断条件说明
     * @param media 媒体输入
     */
    public double probability(String state, String instructions, Media media) {
        return decide(state, new Question.Noul(instructions), media);
    }

    /**
     * 从候选 criteria 中选出最符合的一项
     * @param state 待分析的状态文本
     * @param instructions 选择要求说明
     * @param criteria 候选字典（key 为候选标识，value 为可选说明，可为 null）
     */
    public ChoiceResult choice(String state, String instructions, Map<String, String> criteria) {
        return choice(state, instructions, criteria, null);
    }

    /**
     * 从候选 criteria 中选出最符合的一项
     * @param state 待分析的状态文本
     * @param instructions 选择要求说明
     * @param criteria 候选字典（key 为候选标识，value 为可选说明，可为 null）
     * @param media 媒体输入
     */
    public ChoiceResult choice(String state, String instructions, Map<String, String> criteria, Media media) {
        return decide(state, new Question.Choice(instructions, criteria), media);
    }

    /**
     * 按 criteria（由低到高）打分，返回加权期望分数（0 ~ criteria.size()-1）
     * @param state 待分析的状态文本
     * @param instructions 打分要求说明
     * @param criteria 由低到高的等级名称列表
     */
    public ScoreResult score(String state, String instructions, List<String> criteria) {
        return score(state, instructions, criteria, null);
    }

    /**
     * 按 criteria（由低到高）打分，返回加权期望分数（0 ~ criteria.size()-1）
     * @param state 待分析的状态文本
     * @param instructions 打分要求说明
     * @param criteria 由低到高的等级名称列表
     * @param media 媒体输入
     */
    public ScoreResult score(String state, String instructions, List<String> criteria, Media media) {
        return decide(state, new Question.Score(instructions, criteria), media);
    }

    /**
     * 提问单个问题，返回对应类型的结果
     * @param state 待分析的状态文本
     * @param question 问题
     */
    public <T> T decide(String state, Question<T> question) {
        return decide(state, question, null);
    }

    /**
     * 提问单个问题，返回对应类型的结果
     * @param state 待分析的状态文本
     * @param question 问题
     * @param media 媒体输入
     */
    public <T> T decide(String state, Question<T> question, Media media) {
        return decide(state, DEFAULT_QUESTION_NAME, question, media);
    }

    /**
     * 提问单个命名问题，返回对应类型的结果
     * @param state 待分析的状态文本
     * @param name 问题名称，作为请求 questions 与响应 answers 的键
     * @param question 问题
     */
    public <T> T decide(String state, String name, Question<T> question) {
        return decide(state, name, question, null);
    }

    /**
     * 提问单个命名问题，返回对应类型的结果
     * @param state 待分析的状态文本
     * @param name 问题名称，作为请求 questions 与响应 answers 的键
     * @param question 问题
     * @param media 媒体输入
     */
    public <T> T decide(String state, String name, Question<T> question, Media media) {
        var answerNode = request(body(state, Map.of(name, question.toBody()), media)).get("answers").get(name);
        if (answerNode == null) {
            throw new RefusalException("模型未回答该问题: " + name + "=" + question);
        }
        return question.parse(answerNode);
    }

    /**
     * 对同一状态一次提问多个命名问题，返回结果集，通过 {@link Answers#get(String)} 按问题名称取回对应类型的结果
     * @param state 待分析的状态文本
     * @param questions 问题名称到问题的映射
     */
    public Answers decide(String state, Map<String, ? extends Question<?>> questions) {
        return decide(state, questions, null);
    }

    /**
     * 对同一状态一次提问多个命名问题，返回结果集，通过 {@link Answers#get(String)} 按问题名称取回对应类型的结果
     * @param state 待分析的状态文本
     * @param questions 问题名称到问题的映射
     * @param media 媒体输入
     */
    public Answers decide(String state, Map<String, ? extends Question<?>> questions, Media media) {
        var answersNode = decideForResponse(state, questions, media).get("answers");
        var values = HashMap.<String, Object>newHashMap(questions.size());
        for (var entry : questions.entrySet()) {
            var name = entry.getKey();
            var question = entry.getValue();
            var answerNode = answersNode.get(name);
            if (answerNode == null) {
                throw new RefusalException("模型未回答该问题: " + name + "=" + question);
            }
            values.put(name, question.parse(answerNode));
        }
        return new Answers(values);
    }

    /**
     * 对同一状态一次提问多个命名问题，返回完整的响应
     * @param state 待分析的状态文本
     * @param questions 问题名称到问题的映射
     */
    public ObjectNode decideForResponse(String state, Map<String, ? extends Question<?>> questions) {
        return decideForResponse(state, questions, null);
    }

    /**
     * 对同一状态一次提问多个命名问题，返回完整的响应
     * @param state 待分析的状态文本
     * @param questions 问题名称到问题的映射
     * @param media 媒体输入
     */
    public ObjectNode decideForResponse(String state, Map<String, ? extends Question<?>> questions, Media media) {
        var questionBodies = HashMap.<String, Map<String, Object>>newHashMap(questions.size());
        for (var entry : questions.entrySet()) {
            questionBodies.put(entry.getKey(), entry.getValue().toBody());
        }
        return request(body(state, questionBodies, media));
    }

    private Map<String, Object> body(String state, Map<String, ?> questions, Media media) {
        if (media == null) {
            return Map.of("model", model, "state", state, "questions", questions);
        }
        var images = media.images();
        var audio = media.audio();
        var videos = media.videos();
        var hasImages = !images.isEmpty();
        var hasAudio = !audio.isEmpty();
        var hasVideos = !videos.isEmpty();
        var size = 3 + (hasImages ? 1 : 0) + (hasAudio ? 1 : 0) + (hasVideos ? 1 : 0);
        if (size == 3) {
            return Map.of("model", model, "state", state, "questions", questions);
        }
        var body = HashMap.<String, Object>newHashMap(size);
        body.put("model", model);
        body.put("state", state);
        body.put("questions", questions);
        if (hasImages) body.put("images", images);
        if (hasAudio) body.put("audio", audio);
        if (hasVideos) body.put("videos", videos);
        return body;
    }

    private ObjectNode request(Map<String, Object> body) {
        var spec = RestClientUtils.post()
                .uri(endpoint)
                .contentType(MediaType.APPLICATION_JSON);
        if (authorization != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        var response = spec.body(body).retrieve().body(ObjectNode.class);
        if (response == null || !response.has("answers")) {
            throw new IllegalStateException("systemone 响应为空: " + response);
        }
        return response;
    }

    private static void checkRefusal(Question<?> question, JsonNode answer) {
        if ("refusal".equals(answer.get("type").asText())) {
            throw new RefusalException("模型拒答该问题: " + question + ", answer: " + answer);
        }
    }

    /**
     * 媒体输入
     * @param images 图片URL或data URL列表
     * @param audio 音频base64 data URL列表
     * @param videos 视频base64 data URL列表
     */
    public record Media(List<String> images, List<String> audio, List<String> videos) {

        public Media {
            images = images == null ? List.of() : images;
            audio = audio == null ? List.of() : audio;
            videos = videos == null ? List.of() : videos;
        }

        public static Media images(List<String> images) {
            return new Media(images, List.of(), List.of());
        }

        public static Media audio(List<String> audio) {
            return new Media(List.of(), audio, List.of());
        }

        public static Media videos(List<String> videos) {
            return new Media(List.of(), List.of(), videos);
        }
    }

    /**
     * 决策问题，泛型 T 为该问题的结果类型
     */
    public sealed interface Question<T> {

        /**
         * 转换为单个问题的请求参数（由 SystemOneService 调用）
         */
        Map<String, Object> toBody();

        /**
         * 将 answers 中的单个结果解析为 T（由 SystemOneService 调用）
         * @throws RefusalException 模型拒答该问题时抛出
         */
        T parse(JsonNode answer);

        /**
         * 判断题（noul）：结果为条件成立的概率（0~1）
         * @param instructions 判断条件说明（与 trueDescription、falseDescription 至少提供一个）
         * @param trueDescription 条件成立的可选说明
         * @param falseDescription 条件不成立的可选说明
         */
        record Noul(String instructions, String trueDescription, String falseDescription) implements Question<Double> {

            public Noul(String instructions) {
                this(instructions, null, null);
            }

            @Override
            public Map<String, Object> toBody() {
                var hasInstructions = instructions != null;
                var hasTrueDescription = trueDescription != null;
                var hasFalseDescription = falseDescription != null;
                if (!hasTrueDescription && !hasFalseDescription) {
                    if (hasInstructions) {
                        return Map.of("type", "noul", "instructions", instructions);
                    }
                    return Map.of("type", "noul");
                }
                Map<String, String> criteria;
                if (hasTrueDescription && hasFalseDescription) {
                    criteria = Map.of("true", trueDescription, "false", falseDescription);
                } else if (hasTrueDescription) {
                    criteria = Map.of("true", trueDescription);
                } else {
                    criteria = Map.of("false", falseDescription);
                }
                if (hasInstructions) {
                    return Map.of("type", "noul", "instructions", instructions, "criteria", criteria);
                }
                return Map.of("type", "noul", "criteria", criteria);
            }

            @Override
            public Double parse(JsonNode answer) {
                checkRefusal(this, answer);
                return answer.get("noul").asDouble();
            }
        }

        /**
         * 选择题：从候选 criteria 中选出最符合的一项
         * @param instructions 选择要求说明
         * @param criteria 候选字典（key 为候选标识，value 为可选说明，可为 null）
         */
        record Choice(String instructions, Map<String, String> criteria) implements Question<ChoiceResult> {

            @Override
            public Map<String, Object> toBody() {
                if (instructions == null) {
                    return Map.of("type", "choice", "criteria", criteria);
                }
                return Map.of("type", "choice", "instructions", instructions, "criteria", criteria);
            }

            @Override
            public ChoiceResult parse(JsonNode answer) {
                checkRefusal(this, answer);
                var probabilitiesNode = answer.get("probabilities");
                var probabilities = HashMap.<String, Double>newHashMap(probabilitiesNode.size());
                for (var item : probabilitiesNode.properties()) {
                    probabilities.put(item.getKey(), item.getValue().asDouble());
                }
                return new ChoiceResult(answer.get("choice").asText(), answer.get("confidence").asDouble(), probabilities);
            }
        }

        /**
         * 打分题：按 criteria 顺序（低分到高分）评分，结果为加权期望分数（0 ~ criteria.size()-1）
         * @param instructions 打分要求说明
         * @param criteria 由低到高的等级名称列表
         */
        record Score(String instructions, List<String> criteria) implements Question<ScoreResult> {

            @Override
            public Map<String, Object> toBody() {
                if (instructions == null) {
                    return Map.of("type", "score", "criteria", criteria);
                }
                return Map.of("type", "score", "instructions", instructions, "criteria", criteria);
            }

            @Override
            public ScoreResult parse(JsonNode answer) {
                checkRefusal(this, answer);
                var probabilitiesNode = answer.get("probabilities");
                var probabilities = new double[probabilitiesNode.size()];
                int i = 0;
                for (var item : probabilitiesNode.properties()) {
                    probabilities[i++] = item.getValue().asDouble();
                }
                return new ScoreResult(answer.get("score").asDouble(), answer.get("confidence").asDouble(), probabilities);
            }
        }
    }

    /**
     * 选择题结果
     * @param choice 选中的候选标识
     * @param confidence 置信度
     * @param probabilities 各候选标识对应的概率
     */
    public record ChoiceResult(String choice, double confidence, Map<String, Double> probabilities) {
    }

    /**
     * 打分题结果
     * @param score 加权期望分数
     * @param confidence 置信度
     * @param probabilities 各 level（按 criteria 下标）的概率
     */
    public record ScoreResult(double score, double confidence, double[] probabilities) {
    }

    /**
     * 模型拒答异常
     * @author xiaochen
     */
    public static class RefusalException extends RuntimeException {

        public RefusalException(String message) {
            super(message);
        }
    }

    /**
     * 一次多问的结果集
     */
    public static final class Answers {

        private final Map<String, Object> values;

        private Answers(Map<String, Object> values) {
            this.values = values;
        }

        /**
         * 按问题名称取回结果，返回类型与提问时该问题的结果类型一致
         */
        @SuppressWarnings("unchecked")
        public <T> T get(String name) {
            return (T) values.get(name);
        }
    }
}
