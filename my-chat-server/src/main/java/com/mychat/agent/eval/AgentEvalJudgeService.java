package com.mychat.agent.eval;

import com.mychat.agent.runtime.StructuredOutputRepairService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import com.mychat.config.AgentEvalProperties;
import com.mychat.config.ChatClientRegistry;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * LLM judge：按场景 rubric 对装配后的目标材料评分，要求证据原句可回验；不输出 reasoning。
 * <p>
 * 只评软质量（WAREHOUSE / MAIN_CHAT）；调用异常由调用方落 UNKNOWN 并触发人工复核。
 */
@Component
public class AgentEvalJudgeService {

    private static final Logger log = LoggerFactory.getLogger(AgentEvalJudgeService.class);

    private final ChatClientRegistry registry;
    private final StructuredOutputRepairService repairService;
    private final AgentEvalRubric rubric;
    private final AgentEvalEvidenceVerifier verifier;
    private final AgentEvalProperties properties;

    /** 注入模型注册表、JSON 修复、rubric、证据回验与配置。 */
    public AgentEvalJudgeService(ChatClientRegistry registry,
                                 StructuredOutputRepairService repairService,
                                 AgentEvalRubric rubric,
                                 AgentEvalEvidenceVerifier verifier,
                                 AgentEvalProperties properties) {
        this.registry = registry;
        this.repairService = repairService;
        this.rubric = rubric;
        this.verifier = verifier;
        this.properties = properties;
    }

    /** judge 结果。 */
    public record JudgeResult(String verdict, Double score, List<Map<String, Object>> dimensions,
                              List<Map<String, Object>> evidence, List<String> flags,
                              String summary, Double confidence, String model,
                              int promptTokens, int completionTokens, long elapsedMs,
                              String rubricVersion, String promptHash) {
    }

    /** 对材料执行一次 judge；解析失败/证据不足按规则降档。 */
    public JudgeResult judge(String definitionId, String material) {
        List<AgentEvalRubric.Dim> dims = rubric.dimensions(definitionId);
        if (dims.isEmpty()) {
            throw new IllegalArgumentException("该定义未配置 LLM rubric: " + definitionId);
        }
        long startedAt = System.currentTimeMillis();
        String userPrompt = rubric.userPrompt(definitionId, material);
        var client = clientForJudge();
        ChatResponse response = client.prompt()
                .system(rubric.systemPrompt())
                .user(userPrompt)
                .call()
                .chatResponse();
        String content = response == null || response.getResult() == null
                || response.getResult().getOutput() == null
                ? "" : response.getResult().getOutput().getText();
        if (!StringUtils.hasText(content)) {
            throw new IllegalStateException("judge 返回空内容");
        }
        JudgePayload payload = repairService.parseOrRepair(
                content, JudgePayload.class, rubric.schemaRules(definitionId));
        AgentEvalEvidenceVerifier.Result verified = verifier.verify(payload, dims, material);
        String verdict = AgentEvalVerdict.rubricVerdict(
                verified.average(), verified.minScore(), false);
        if ("PASS".equals(verdict) && verified.anyUnverified()) {
            verdict = "WARN";
        }
        List<String> flags = new ArrayList<>(verified.flags());
        if ("PASS".equals(verdict) && flags.contains("LOW_CONFIDENCE")) {
            verdict = "WARN";
        }
        List<Map<String, Object>> evidence = flattenEvidence(verified.dimensions());
        String summary = payload == null || payload.summary() == null
                ? "" : AgentEvalSanitizer.truncate(payload.summary().trim(), 300);
        Double confidence = payload == null || payload.confidence() == null
                ? null : Math.max(0.0, Math.min(1.0, payload.confidence()));
        Usage usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
        int promptTokens = usage == null || usage.getPromptTokens() == null
                ? 0 : usage.getPromptTokens();
        int completionTokens = usage == null || usage.getCompletionTokens() == null
                ? 0 : usage.getCompletionTokens();
        String model = response.getMetadata() == null || response.getMetadata().getModel() == null
                ? "" : response.getMetadata().getModel();
        return new JudgeResult(verdict, verified.average(), verified.dimensions(), evidence,
                flags, summary, confidence, model, promptTokens, completionTokens,
                System.currentTimeMillis() - startedAt, rubric.version(definitionId),
                sha256(rubric.version(definitionId) + "|" + material));
    }

    /** 取 judge 客户端：配置了 judge-model 优先，失败回落默认 workflow 客户端。 */
    private org.springframework.ai.chat.client.ChatClient clientForJudge() {
        String modelId = properties.getJudgeModel();
        if (StringUtils.hasText(modelId)) {
            try {
                return registry.workflowFor(modelId.trim());
            } catch (RuntimeException exception) {
                log.warn("judge-model 不可用，回落默认 workflow 客户端: {}", exception.getMessage());
            }
        }
        return registry.workflow();
    }

    /** 把各维度证据合并成顶层列表，标注 dimension。 */
    private static List<Map<String, Object>> flattenEvidence(
            List<Map<String, Object>> dimensions) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (Map<String, Object> dim : dimensions) {
            Object rows = dim.get("evidence");
            if (!(rows instanceof List<?> list)) {
                continue;
            }
            for (Object row : list) {
                if (row instanceof Map<?, ?> map) {
                    Map<String, Object> item = new java.util.LinkedHashMap<>();
                    item.put("dimension", dim.get("key"));
                    map.forEach((key, value) -> item.put(String.valueOf(key), value));
                    out.add(item);
                }
            }
        }
        return out;
    }

    /** 计算 prompt 指纹（前 16 位 hex）。 */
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
}
