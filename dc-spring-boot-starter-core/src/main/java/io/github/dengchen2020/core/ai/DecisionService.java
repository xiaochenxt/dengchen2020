package io.github.dengchen2020.core.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.dengchen2020.core.utils.RestClientUtils;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 决策服务，用于对输入文本回答判断、选择、打分问题
 * @author xiaochen
 */
public class DecisionService {

    private final String endpoint;
    private final String model;
    private final String authorization;

    public DecisionService(String baseUrl, String model, String apiKey) {
        this.endpoint = baseUrl + "/decisions";
        this.model = model;
        this.authorization = StringUtils.hasText(apiKey) ? "Bearer " + apiKey : null;
    }

    /**
     * 判断条件是否成立，返回成立概率（0~1）
     * @param input 待分析的输入文本
     * @param instructions 判断条件说明
     */
    public double probability(String input, String instructions) {
        return decide(input, new Question.Predicate(instructions));
    }

    /**
     * 从候选 options 中选出最符合的一项
     * @param input 待分析的输入文本
     * @param instructions 选择要求说明
     * @param options 候选选项列表（value 为候选标识，description 为可选说明）
     */
    public ChoiceResult choice(String input, String instructions, List<Option> options) {
        return decide(input, new Question.Choice(instructions, options));
    }

    /**
     * 按 levels（由低到高，至少2个）打分，返回加权期望分数（0 ~ levels.size()-1）
     * @param input 待分析的输入文本
     * @param instructions 打分要求说明
     * @param levels 由低到高的等级列表（label 为等级名称，description 为可选说明）
     */
    public ScoreResult score(String input, String instructions, List<Level> levels) {
        return decide(input, new Question.Score(instructions, levels));
    }

    /**
     * 提问单个问题，返回对应类型的结果
     * @param input 待分析的输入文本
     * @param question 问题
     */
    public <T> T decide(String input, Question<T> question) {
        var body = Map.of("model", model, "input", input, "questions", List.of(question.toBody()));
        var answer = request(body).get("answers").get(0);
        return question.parse(answer);
    }

    /**
     * 对同一输入一次提问多个问题，返回结果集，通过 {@link Answers#get(Question)} 按原问题实例取回对应类型的结果
     * @param input 待分析的输入文本
     * @param questions 问题列表
     */
    public Answers decide(String input, List<? extends Question<?>> questions) {
        var answersNode = decideForResponse(input, questions).get("answers");
        if (answersNode.size() != questions.size()) {
            throw new IllegalStateException("decision answers 数量与 questions 不一致: " + answersNode);
        }
        var values = HashMap.<Question<?>, Object>newHashMap(questions.size());
        for (int i = 0; i < questions.size(); i++) {
            var question = questions.get(i);
            values.put(question, question.parse(answersNode.get(i)));
        }
        return new Answers(values);
    }

    /**
     * 对同一输入一次提问多个问题，返回完整的响应
     * @param input 待分析的输入文本
     * @param questions 问题列表
     */
    public ObjectNode decideForResponse(String input, List<? extends Question<?>> questions) {
        var questionBodies = new ArrayList<Map<String, Object>>(questions.size());
        for (var question : questions) {
            questionBodies.add(question.toBody());
        }
        return request(Map.of("model", model, "input", input, "questions", questionBodies));
    }

    private ObjectNode request(Map<String, Object> body) {
        var spec = RestClientUtils.post()
                .uri(endpoint)
                .contentType(MediaType.APPLICATION_JSON);
        if (authorization != null) {
            spec = spec.header(HttpHeaders.AUTHORIZATION, authorization);
        }
        var response = spec.body(body).retrieve().body(ObjectNode.class);
        if (response == null || !response.has("answers") || response.get("answers").isEmpty()) {
            throw new IllegalStateException("decision 响应为空: " + response);
        }
        return response;
    }

    private static void checkRefusal(Question<?> question, JsonNode answer) {
        if ("refusal".equals(answer.get("type").asText())) {
            throw new RefusalException("模型拒答该问题: " + question + ", answer: " + answer);
        }
    }

    /**
     * 决策问题，泛型 T 为该问题的结果类型
     */
    public sealed interface Question<T> {

        /**
         * 转换为单个问题的请求参数（由 DecisionService 调用）
         */
        Map<String, Object> toBody();

        /**
         * 将 answers 中的单个结果解析为 T（由 DecisionService 调用）
         * @throws RefusalException 模型拒答该问题时抛出
         */
        T parse(JsonNode answer);

        /**
         * 判断题：结果为条件成立的概率（0~1）
         * @param instructions 判断条件说明
         */
        record Predicate(String instructions) implements Question<Double> {

            @Override
            public Map<String, Object> toBody() {
                return Map.of("type", "predicate", "instructions", instructions);
            }

            @Override
            public Double parse(JsonNode answer) {
                checkRefusal(this, answer);
                return answer.get("probability").asDouble();
            }
        }

        /**
         * 选择题：从候选 options 中选出最符合的一项
         * @param instructions 选择要求说明
         * @param options 候选选项列表（value 为候选标识，description 为可选说明）
         */
        record Choice(String instructions, List<Option> options) implements Question<ChoiceResult> {

            @Override
            public Map<String, Object> toBody() {
                var choices = new ArrayList<Map<String, Object>>(options.size());
                for (var option : options) {
                    var value = option.value();
                    var description = option.description();
                    choices.add(description != null
                            ? Map.of("value", value, "description", description)
                            : Map.of("value", value));
                }
                return Map.of("type", "choice", "instructions", instructions, "choices", choices);
            }

            @Override
            public ChoiceResult parse(JsonNode answer) {
                checkRefusal(this, answer);
                var probabilitiesNode = answer.get("probabilities");
                var probabilities = HashMap.<String, Double>newHashMap(probabilitiesNode.size());
                for (var item : probabilitiesNode) {
                    probabilities.put(item.get("value").asText(), item.get("probability").asDouble());
                }
                return new ChoiceResult(answer.get("choice").asText(), answer.get("confidence").asDouble(), probabilities);
            }
        }

        /**
         * 打分题：按 levels 顺序（低分到高分，至少2个）评分，结果为加权期望分数（0 ~ levels.size()-1）
         * @param instructions 打分要求说明
         * @param levels 由低到高的等级列表（label 为等级名称，description 为可选说明）
         */
        record Score(String instructions, List<Level> levels) implements Question<ScoreResult> {

            @Override
            public Map<String, Object> toBody() {
                var levelItems = new ArrayList<Map<String, Object>>(levels.size());
                for (var level : levels) {
                    var label = level.label();
                    var description = level.description();
                    levelItems.add(description != null
                            ? Map.of("label", label, "description", description)
                            : Map.of("label", label));
                }
                return Map.of("type", "score", "instructions", instructions, "levels", levelItems);
            }

            @Override
            public ScoreResult parse(JsonNode answer) {
                checkRefusal(this, answer);
                var probabilitiesNode = answer.get("probabilities");
                var probabilities = new double[probabilitiesNode.size()];
                for (int i = 0; i < probabilities.length; i++) {
                    probabilities[i] = probabilitiesNode.get(i).get("probability").asDouble();
                }
                return new ScoreResult(answer.get("score").asDouble(), answer.get("confidence").asDouble(), probabilities);
            }
        }
    }

    /**
     * 选择题候选值
     * @param value 候选值
     * @param description 可选的说明文字（传入后参与模型判断）
     */
    public record Option(String value, String description) {

        public Option(String value) {
            this(value, null);
        }

        public Option(boolean value) {
            this(Boolean.toString(value));
        }

        public Option(boolean value, String description) {
            this(Boolean.toString(value), description);
        }
    }

    /**
     * 打分题等级
     * @param label 等级标签
     * @param description 可选的等级说明（传入后参与模型判断）
     */
    public record Level(String label, String description) {

        public Level(String label) {
            this(label, null);
        }
    }

    /**
     * 选择题结果
     * @param choice 选中的 value
     * @param confidence 置信度
     * @param probabilities 各候选 value 对应的概率
     */
    public record ChoiceResult(String choice, double confidence, Map<String, Double> probabilities) {
    }

    /**
     * 打分题结果
     * @param score 加权期望分数
     * @param confidence 置信度
     * @param probabilities 各 level（按下标）的概率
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

        private final Map<Question<?>, Object> values;

        private Answers(Map<Question<?>, Object> values) {
            this.values = values;
        }

        /**
         * 按提问时的问题实例取回结果，返回类型与 question 声明的结果类型一致
         */
        @SuppressWarnings("unchecked")
        public <T> T get(Question<T> question) {
            return (T) values.get(question);
        }
    }
}
