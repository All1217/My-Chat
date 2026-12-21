package com.mychat.agent.eval;

import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.service.agent.pipeline.ChatTurnContext;
import com.mychat.vo.EvaluateOptimizeResultVO;
import com.mychat.vo.EvaluateOptimizeRoundVO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 主聊天写盘质量环 → 评估台账（run.quality.main-chat-loop@1）。
 * <p>质量环是生成期自我修订，不是事后质量度量；这里只把它的轮次/通过位落账并标 SKIPPED 原因。
 */
@Component
public class AgentEvalQualityLoopRecorder {

    private static final Logger log = LoggerFactory.getLogger(AgentEvalQualityLoopRecorder.class);

    private final AgentEvalAssessmentService assessments;
    private final AgentEvalProperties properties;

    /** 注入台账与配置。 */
    public AgentEvalQualityLoopRecorder(AgentEvalAssessmentService assessments,
                                        AgentEvalProperties properties) {
        this.assessments = assessments;
        this.properties = properties;
    }

    /** 记录质量环结果；异常 fail-open。 */
    public void recordResult(ChatTurnContext ctx, EvaluateOptimizeResultVO result) {
        if (!properties.isEnabled() || ctx == null || result == null) {
            return;
        }
        try {
            String runId = runId(ctx);
            AgentEvalAssessment row = baseRow(ctx, runId);
            boolean passed = result.isPassed();
            row.setVerdict(passed ? "PASS" : "FAIL");
            List<Map<String, Object>> dimensions = new ArrayList<>();
            if (result.getRounds() != null) {
                for (EvaluateOptimizeRoundVO round : result.getRounds()) {
                    Map<String, Object> dim = new LinkedHashMap<>();
                    dim.put("key", "round_" + round.getIteration());
                    dim.put("label", "第 " + round.getIteration() + " 轮");
                    dim.put("score", round.isEvaluationPass() ? 1 : 0);
                    dim.put("max", 1);
                    dim.put("ruleCheckPassed", round.isRuleCheckPassed());
                    dim.put("evaluationPass", round.isEvaluationPass());
                    dim.put("comment", AgentEvalSanitizer.truncate(
                            round.getFeedback() == null ? "" : round.getFeedback(), 200));
                    dimensions.add(dim);
                }
            }
            row.setDimensions(new ArrayList<>(dimensions));
            Map<String, Object> attributes = new LinkedHashMap<>();
            attributes.put("finishedReason", result.getFinishedReason());
            attributes.put("rounds", result.getRounds() == null ? 0 : result.getRounds().size());
            row.setAttributes(attributes);
            row.setManualReviewRequired(!passed);
            row.setReviewStatus(passed ? "NONE" : "PENDING");
            row.setSampleReason("QUALITY_LOOP");
            assessments.record(row);
        } catch (RuntimeException exception) {
            log.warn("记录质量环台账失败: {}", exception.getMessage());
        }
    }

    /** 质量环未触发/跳过：写 SKIPPED + 原因，保证未评估有原因。 */
    public void recordSkipped(ChatTurnContext ctx, String reason) {
        if (!properties.isEnabled() || ctx == null) {
            return;
        }
        try {
            String runId = runId(ctx);
            AgentEvalAssessment row = baseRow(ctx, runId);
            row.setVerdict("SKIPPED");
            row.setSkipReason(AgentEvalSanitizer.truncate(
                    reason == null || reason.isBlank() ? "未触发" : reason, 200));
            row.setSampleReason("QUALITY_LOOP");
            row.setManualReviewRequired(false);
            row.setReviewStatus("NONE");
            assessments.record(row);
        } catch (RuntimeException exception) {
            log.warn("记录质量环跳过原因失败: {}", exception.getMessage());
        }
    }

    /** 公共字段。 */
    private AgentEvalAssessment baseRow(ChatTurnContext ctx, String runId) {
        LocalDateTime now = LocalDateTime.now();
        AgentEvalAssessment row = new AgentEvalAssessment();
        row.setDefinitionId(EvalDefinitions.QUALITY_MAIN_LOOP);
        row.setFamily(EvalDefinitions.FAMILY_QUALITY);
        row.setScenario("MAIN_CHAT");
        row.setSubjectType("RUN");
        row.setSubjectId(runId);
        row.setRunId(runId);
        row.setEvalKind("QUALITY");
        row.setTriggerType("ONLINE");
        row.setEvaluatorType("RULE");
        row.setSourceType("RUN");
        row.setSourceId(runId);
        row.setOccurredAt(now);
        row.setCreatedAt(now);
        row.setFinishedAt(now);
        row.setTokens(0);
        row.setElapsedMs(0L);
        return row;
    }

    /** 取 Run ID：优先正式 runContext，回退 turnId。 */
    private static String runId(ChatTurnContext ctx) {
        return ctx.getRunContext() != null && ctx.getRunContext().runId() != null
                ? ctx.getRunContext().runId() : ctx.getTurnId();
    }
}
