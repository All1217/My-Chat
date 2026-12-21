package com.mychat.agent.quality;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.eval.AgentEvalSanitizer;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.util.StringUtils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 使用明确 rubric 评价最终输出，不公开 evaluator reasoning。
 * <p>score-review 采用 0–100 刻度（锚点 0/60/80/100，pass≥80）；explicit-rubric 沿用业务 rubric。
 */
public class RubricAgentQualityPolicy implements AgentQualityPolicy {

    private final String id;
    private final String defaultRubric;
    private final ChatClient chatClient;

    /** 创建场景 evaluator。 */
    public RubricAgentQualityPolicy(
            String id, String defaultRubric, ChatClient chatClient) {
        this.id = id;
        this.defaultRubric = defaultRubric;
        this.chatClient = chatClient;
    }

    /** 返回策略 ID。 */
    @Override
    public String id() {
        return id;
    }

    /** 对成功输出执行一次结构化评价，并把公开安全指标写入 metrics。 */
    @Override
    public AgentRunResult evaluate(AgentRunRequest request, AgentRunResult result) {
        if (result.status() != AgentRunResult.Status.SUCCEEDED) {
            return result;
        }
        String rubric = String.valueOf(
                request.parameters().getOrDefault("rubric", defaultRubric));
        if (!StringUtils.hasText(rubric)) {
            return withMetrics(result, Map.of(
                    "qualityPolicy", id, "qualitySkipped", true));
        }
        long startedAt = System.currentTimeMillis();
        ResponseEntity<ChatResponse, Evaluation> response;
        try {
            response = chatClient.prompt()
                    .system("""
                            你是结果质量评价器。按 0–100 评分并输出 pass、score、feedback；不要输出思维过程。
                            评分锚点：0=完全不可用或答非所问；60=基本可用但关键缺口明显；80=达标（默认通过线）；100=优秀且证据充分。
                            只有当结果达成目标、证据支撑充分且遵循约束时才给 pass=true；分数与 pass 必须一致（<80 不得 pass=true）。
                            """)
                    .user("评价标准：\n" + rubric + "\n\n待评价结果：\n" + result.output())
                    .call()
                    .responseEntity(Evaluation.class);
        } catch (RuntimeException exception) {
            // 评估异常 fail-open：不改变 Run 结果，只标未评原因，交给人工/后续重跑
            Map<String, Object> metrics = new LinkedHashMap<>();
            metrics.put("qualityPolicy", id);
            metrics.put("qualitySkipped", true);
            metrics.put("qualityError", AgentEvalSanitizer.errorSummary(exception.getMessage()));
            return withMetrics(result, metrics);
        }
        Evaluation evaluation = response == null ? null : response.getEntity();
        Evaluation safe = evaluation == null
                ? new Evaluation(false, 0, "评价器未返回结果") : evaluation;
        int score = Math.max(0, Math.min(100, safe.score()));
        boolean passed = safe.pass() && score >= 80;
        String feedback = AgentEvalSanitizer.truncate(
                safe.feedback() == null ? "" : safe.feedback().trim(), 500);
        ChatResponse chatResponse = response.getResponse();
        Usage usage = chatResponse == null || chatResponse.getMetadata() == null
                ? null : chatResponse.getMetadata().getUsage();
        int promptTokens = usage == null || usage.getPromptTokens() == null
                ? 0 : usage.getPromptTokens();
        int completionTokens = usage == null || usage.getCompletionTokens() == null
                ? 0 : usage.getCompletionTokens();
        String model = chatResponse == null || chatResponse.getMetadata() == null
                || chatResponse.getMetadata().getModel() == null
                ? "" : chatResponse.getMetadata().getModel();
        Map<String, Object> metrics = new LinkedHashMap<>();
        metrics.put("qualityPolicy", id);
        metrics.put("qualityPassed", passed);
        metrics.put("qualityScore", score);
        metrics.put("manualReviewRequired", !passed);
        metrics.put("qualityFeedback", feedback);
        metrics.put("qualityEvaluatorModel", model);
        metrics.put("qualityPromptTokens", promptTokens);
        metrics.put("qualityCompletionTokens", completionTokens);
        metrics.put("qualityElapsedMs", System.currentTimeMillis() - startedAt);
        metrics.put("qualityRubricVersion", rubricVersion());
        metrics.put("qualityRubricSha256", sha256(rubric));
        return withMetrics(result, metrics);
    }

    /** 口径版本：score-review 为 v2，explicit-rubric 为 v1。 */
    private String rubricVersion() {
        return "score-review".equals(id) ? "score-review-v2" : "explicit-rubric-v1";
    }

    /** 合并质量指标。 */
    private AgentRunResult withMetrics(
            AgentRunResult result, Map<String, Object> qualityMetrics) {
        Map<String, Object> metrics = new LinkedHashMap<>(result.metrics());
        metrics.putAll(qualityMetrics);
        return new AgentRunResult(
                result.status(), result.output(), result.steps(),
                result.errorMessage(), metrics);
    }

    /** 计算 rubric 指纹（前 16 位 hex），避免明文 rubric 进入台账。 */
    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                sb.append(String.format("%02x", hash[i]));
            }
            return sb.toString();
        } catch (Exception exception) {
            return "unavailable";
        }
    }

    /** evaluator 结构化输出。 */
    public record Evaluation(boolean pass, int score, String feedback) {
    }
}
