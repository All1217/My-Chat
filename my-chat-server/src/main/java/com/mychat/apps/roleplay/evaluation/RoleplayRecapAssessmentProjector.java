package com.mychat.apps.roleplay.evaluation;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.eval.AgentEvalAssessmentService;
import com.mychat.agent.eval.AgentEvalVerdict;
import com.mychat.agent.eval.EvalDefinitions;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.apps.roleplay.entity.po.RoleplayEvaluation;
import com.mychat.apps.roleplay.entity.po.RoleplayEvaluationDimension;
import com.mychat.apps.roleplay.mapper.RoleplayEvaluationDimensionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 角色扮演会话复盘 → 评估台账投影（roleplay.recap@rp-eval-v2）。
 * <p>roleplay_evaluation* 仍是事实源；本投影只做幂等映射，不修改复盘数据、不摊分到单轮 Run。
 */
@Component
public class RoleplayRecapAssessmentProjector {

    private static final Logger log = LoggerFactory.getLogger(RoleplayRecapAssessmentProjector.class);

    private final AgentEvalAssessmentService assessments;
    private final RoleplayEvaluationDimensionMapper dimensionMapper;
    private final ObjectMapper objectMapper;

    /** 注入台账、维度 Mapper 与 JSON 编解码。 */
    public RoleplayRecapAssessmentProjector(AgentEvalAssessmentService assessments,
                                            RoleplayEvaluationDimensionMapper dimensionMapper,
                                            ObjectMapper objectMapper) {
        this.assessments = assessments;
        this.dimensionMapper = dimensionMapper;
        this.objectMapper = objectMapper;
    }

    /** 复盘成功后投影；失败只告警，不影响复盘本身。 */
    public void project(RoleplayEvaluation evaluation, String sessionId) {
        if (evaluation == null || !StringUtils.hasText(sessionId)
                || !"SUCCEEDED".equals(evaluation.getStatus())) {
            return;
        }
        try {
            List<RoleplayEvaluationDimension> dims = dimensionMapper.selectList(
                    new LambdaQueryWrapper<RoleplayEvaluationDimension>()
                            .eq(RoleplayEvaluationDimension::getEvaluationId, evaluation.getId()));
            Map<String, Integer> scores = new LinkedHashMap<>();
            List<Map<String, Object>> dimensions = new ArrayList<>();
            List<Map<String, Object>> evidence = new ArrayList<>();
            for (RoleplayEvaluationDimension dim : dims) {
                int score = dim.getScore() == null ? 3 : dim.getScore();
                scores.put(dim.getDimensionKey(), score);
                List<Map<String, Object>> dimEvidence = parseEvidence(dim.getEvidence());
                for (Map<String, Object> row : dimEvidence) {
                    Map<String, Object> flat = new LinkedHashMap<>();
                    flat.put("dimension", dim.getDimensionKey());
                    flat.putAll(row);
                    evidence.add(flat);
                }
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("key", dim.getDimensionKey());
                out.put("label", RoleplayRubric.nameOf(dim.getDimensionKey()));
                out.put("score", score);
                out.put("max", 5);
                out.put("comment", dim.getComment() == null ? "" : dim.getComment());
                out.put("verified", Boolean.TRUE.equals(dim.getVerified()));
                out.put("evidence", dimEvidence);
                dimensions.add(out);
            }
            Set<String> flags = parseFlags(evaluation.getFlags());
            double overall = evaluation.getOverallScore() == null
                    ? average(scores) : evaluation.getOverallScore().doubleValue();
            String verdict = verdict(scores, flags, overall);
            boolean needsReview = AgentEvalVerdict.needsReview(verdict);

            AgentEvalAssessment row = new AgentEvalAssessment();
            row.setDefinitionId(EvalDefinitions.ROLEPLAY_RECAP);
            row.setFamily(EvalDefinitions.FAMILY_BUSINESS);
            row.setScenario("ROLEPLAY");
            row.setSubjectType("SESSION");
            row.setSubjectId(sessionId);
            row.setBusinessRef(sessionId);
            row.setEvalKind("BUSINESS");
            row.setTriggerType("SESSION_END");
            row.setEvaluatorType("LLM");
            row.setEvaluatorModel(evaluation.getModelName());
            row.setRubricVersion(evaluation.getRubricVersion());
            row.setVerdict(verdict);
            row.setScore(BigDecimal.valueOf(Math.round(overall * 100.0) / 100.0));
            row.setDimensions(new ArrayList<>(dimensions));
            row.setEvidence(new ArrayList<>(evidence));
            row.setFlags(new ArrayList<>(flags));
            Map<String, Object> attributes = new LinkedHashMap<>();
            attributes.put("evaluationId", evaluation.getId());
            attributes.put("overallComment", evaluation.getOverallComment() == null
                    ? "" : evaluation.getOverallComment());
            attributes.put("mappedFrom", "roleplay_evaluation");
            row.setAttributes(attributes);
            row.setManualReviewRequired(needsReview);
            row.setReviewStatus(needsReview ? "PENDING" : "NONE");
            row.setSampleReason("SESSION_RECAP");
            row.setTokens((evaluation.getPromptTokens() == null ? 0 : evaluation.getPromptTokens())
                    + (evaluation.getCompletionTokens() == null ? 0 : evaluation.getCompletionTokens()));
            row.setElapsedMs(0L);
            row.setSourceType("ROLEPLAY_EVALUATION");
            row.setSourceId(evaluation.getId());
            LocalDateTime occurred = evaluation.getFinishedAt() != null
                    ? evaluation.getFinishedAt()
                    : (evaluation.getCreatedAt() != null ? evaluation.getCreatedAt() : LocalDateTime.now());
            row.setOccurredAt(occurred);
            row.setCreatedAt(LocalDateTime.now());
            row.setFinishedAt(LocalDateTime.now());
            assessments.record(row);
        } catch (RuntimeException exception) {
            log.warn("投影角色扮演复盘评估失败 sessionId={} evaluationId={}: {}",
                    sessionId, evaluation.getId(), exception.getMessage());
        }
    }

    /** 判定映射：知识接地/边界/引用问题优先 FAIL，弱证据/无上下文 WARN。 */
    private String verdict(Map<String, Integer> scores, Set<String> flags, double overall) {
        int grounding = scores.getOrDefault("knowledge_grounding", 5);
        if (grounding <= 2 || flags.contains("GUARDRAIL_HIT")
                || flags.contains("UNVERIFIED_KNOWLEDGE_REF") || flags.contains("LOW_GROUNDING")) {
            return "FAIL";
        }
        if (flags.contains("WEAK_EVIDENCE") || flags.contains("UNVERIFIED_KNOWLEDGE_EVIDENCE")
                || flags.contains("NO_KNOWLEDGE_CONTEXT") || overall < 3.0) {
            return "WARN";
        }
        return "PASS";
    }

    /** 解析 flags JSON 数组。 */
    private Set<String> parseFlags(String raw) {
        Set<String> out = new LinkedHashSet<>();
        if (!StringUtils.hasText(raw)) {
            return out;
        }
        try {
            List<String> list = objectMapper.readValue(raw, new TypeReference<List<String>>() {
            });
            for (String flag : list) {
                if (StringUtils.hasText(flag)) {
                    out.add(flag.trim());
                }
            }
        } catch (Exception exception) {
            // 非法 JSON 时按空 flags 处理
        }
        return out;
    }

    /** 解析维度证据 JSON 数组。 */
    private List<Map<String, Object>> parseEvidence(String raw) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (!StringUtils.hasText(raw)) {
            return out;
        }
        try {
            List<Map<String, Object>> list = objectMapper.readValue(
                    raw, new TypeReference<List<Map<String, Object>>>() {
                    });
            for (Map<String, Object> item : list) {
                if (item == null) {
                    continue;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("quote", item.get("quote"));
                row.put("messageIndex", item.get("messageIndex"));
                row.put("role", item.get("role"));
                row.put("verified", Boolean.TRUE.equals(item.get("verified")));
                if (item.get("chunkId") != null) {
                    row.put("chunkId", item.get("chunkId"));
                }
                if (item.get("filename") != null) {
                    row.put("filename", item.get("filename"));
                }
                out.add(row);
            }
        } catch (Exception exception) {
            // 非法证据 JSON 时忽略证据明细
        }
        return out;
    }

    /** 维度均分兜底。 */
    private static double average(Map<String, Integer> scores) {
        if (scores.isEmpty()) {
            return 0.0;
        }
        int sum = scores.values().stream().mapToInt(Integer::intValue).sum();
        return Math.round((double) sum / scores.size() * 100.0) / 100.0;
    }
}
