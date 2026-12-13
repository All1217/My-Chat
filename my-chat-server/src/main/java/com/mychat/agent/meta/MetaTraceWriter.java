package com.mychat.agent.meta;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.PublicProgressEvent;
import com.mychat.agent.runtime.AgentRunListener;
import com.mychat.agent.trace.AgentProgressHub;
import com.mychat.entity.po.AgentMetaAssessment;
import com.mychat.entity.po.AgentMetaRun;
import com.mychat.entity.po.AgentReflection;
import com.mychat.mapper.AgentMetaAssessmentMapper;
import com.mychat.mapper.AgentMetaRunMapper;
import com.mychat.mapper.AgentReflectionMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 元认知的落库与公开进度发布。
 * <p>
 * 所有写库与推送都 fail-open：元认知是增强能力，不能因为它打断主链路。
 */
@Component
public class MetaTraceWriter implements AgentRunListener {

    private static final Logger log = LoggerFactory.getLogger(MetaTraceWriter.class);

    private final AgentMetaRunMapper runMapper;
    private final AgentMetaAssessmentMapper assessmentMapper;
    private final AgentReflectionMapper reflectionMapper;
    private final AgentProgressHub progressHub;

    /** 注入三个 Mapper 与公开进度桥。 */
    public MetaTraceWriter(AgentMetaRunMapper runMapper,
                           AgentMetaAssessmentMapper assessmentMapper,
                           AgentReflectionMapper reflectionMapper,
                           AgentProgressHub progressHub) {
        this.runMapper = runMapper;
        this.assessmentMapper = assessmentMapper;
        this.reflectionMapper = reflectionMapper;
        this.progressHub = progressHub;
    }

    /** Run 开始时不建行：等首次自评时再懒建，避免与 Run 落库顺序竞争。 */
    @Override
    public void onRunStarted(AgentRunRequest request, AgentScenarioProfile profile) {
        // 懒建，见 ensureRun
    }

    /**
     * 懒建元认知主账；已存在则跳过。
     *
     * @return 是否可用（行存在或成功创建）
     */
    public boolean ensureRun(MetaContext ctx, BudgetEnvelope envelope, String mode,
                             String policyVersion) {
        String runId = ctx.runId();
        try {
            if (runMapper.selectById(runId) != null) {
                return true;
            }
            AgentMetaRun row = new AgentMetaRun();
            row.setId(runId);
            row.setScenario(ctx.profile().scenarioId().name());
            row.setProfileVersion(ctx.profile().version());
            row.setMetaMode(mode);
            row.setPolicyId(policyVersion);
            row.setEnvelopeFloor(envelope.floor());
            row.setEnvelopeCeiling(envelope.ceiling());
            row.setEnvelopeUsed(0);
            row.setBudgetExtensions(0);
            row.setMetaCalls(0);
            row.setReflectionRounds(0);
            row.setReflectionVetoes(0);
            row.setPlanVersion(0);
            row.setMetaDegraded(false);
            row.setManualReviewRequired(false);
            row.setDelivered(false);
            row.setCreatedAt(LocalDateTime.now());
            row.setUpdatedAt(LocalDateTime.now());
            runMapper.insert(row);
            return true;
        } catch (RuntimeException exception) {
            log.debug("元认知主账懒建失败 runId={}: {}", runId, exception.getMessage());
            return false;
        }
    }

    /** 落一次评分快照；同时推一条公开进度。 */
    public void assessment(MetaContext ctx, MetaFeatures features, double stopScore,
                           MetaAssessment assessment, MetaUsage usage, String source) {
        try {
            AgentMetaAssessment row = new AgentMetaAssessment();
            row.setId(ctx.runId() + "-ma-" + ctx.nextStepIndex() + "-" + source);
            row.setRunId(ctx.runId());
            row.setStepIndex(Math.max(1, ctx.nextStepIndex()));
            row.setSource(source);
            row.setMode(assessment == null ? null : assessment.mode());
            row.setStopScore(decimal(stopScore));
            row.setConfidence(decimal(features.confidence()));
            row.setEvidenceCoverage(decimal(features.evidenceCoverage()));
            row.setPlanCompletion(decimal(features.planCompletion()));
            row.setFeatures(features.deterministicView());
            row.setBlockingGaps(assessment == null ? List.of()
                    : List.copyOf(assessment.blockingGaps()));
            row.setModelName(usage == null ? "" : usage.modelName());
            row.setPromptTokens(usage == null ? 0 : usage.promptTokens());
            row.setCompletionTokens(usage == null ? 0 : usage.completionTokens());
            row.setElapsedMs(ctx.elapsedMs());
            row.setCreatedAt(LocalDateTime.now());
            assessmentMapper.insert(row);
            publish(ctx.runId(), ctx.runId() + "-meta-" + ctx.nextStepIndex(),
                    PublicProgressEvent.Type.META, "元认知自评",
                    summary(assessment, stopScore),
                    details(assessment, features, stopScore));
        } catch (RuntimeException exception) {
            log.debug("落评分快照失败 runId={}: {}", ctx.runId(), exception.getMessage());
        }
    }

    /** 落一条交付前反思；round 从 1 开始。 */
    public void reflection(MetaContext ctx, int planVersion, int round, String trigger,
                           String subjectKind, ReflectionOrchestrator.Outcome outcome) {
        try {
            AgentReflection row = new AgentReflection();
            row.setId(ctx.runId() + "-rf-" + round);
            row.setRunId(ctx.runId());
            row.setPlanVersion(Math.max(1, planVersion));
            row.setRound(round);
            row.setTrigger(trigger);
            // 落库值必须命中 subject_kind 的 CHECK，不能拿 trigger 顶替
            row.setSubjectKind(subjectKind);
            row.setVerdict(outcome.verdict());
            row.setDecidedBy(outcome.decidedBy());
            row.setFindings(List.copyOf(outcome.findings()));
            row.setVetoUsed(!outcome.pass());
            row.setElapsedMs(0L);
            row.setCreatedAt(LocalDateTime.now());
            reflectionMapper.insert(row);
            publish(ctx.runId(), ctx.runId() + "-reflect-" + round,
                    PublicProgressEvent.Type.REFLECT, "交付前反思",
                    outcome.verdict() + (outcome.pass() ? "（放行）" : "（打回）"),
                    Map.of("round", round, "verdict", outcome.verdict(),
                            "decidedBy", outcome.decidedBy()));
        } catch (RuntimeException exception) {
            log.debug("落反思结论失败 runId={}: {}", ctx.runId(), exception.getMessage());
        }
    }

    /** 推一条计划事件。 */
    public void plan(String runId, PlanLedger.Snapshot snapshot) {
        if (snapshot == null || !snapshot.present()) {
            return;
        }
        publish(runId, runId + "-plan-" + snapshot.version(),
                PublicProgressEvent.Type.PLAN, "计划与待办",
                "计划 v" + snapshot.version() + "：" + snapshot.total() + " 项，已完成 "
                        + snapshot.done(),
                Map.of("planVersion", snapshot.version(), "items", snapshot.total(),
                        "done", snapshot.done()));
    }

    /** 推一条预算伸缩事件。 */
    public void budget(String runId, int from, int to) {
        publish(runId, runId + "-budget-" + to, PublicProgressEvent.Type.BUDGET,
                "步数预算", "预算从 " + from + " 扩到 " + to,
                Map.of("from", from, "to", to));
    }

    /** Run 结束时回写总结；不存在则忽略。 */
    public void complete(String runId, MetaSummary summary) {
        try {
            AgentMetaRun patch = new AgentMetaRun();
            patch.setId(runId);
            patch.setStopReason(summary.stopReason());
            patch.setStopScore(decimal(summary.stopScore()));
            patch.setConfidenceRaw(decimal(summary.confidenceRaw()));
            patch.setConfidenceCalibrated(decimal(summary.confidenceCalibrated()));
            patch.setPlanVersion(summary.planVersion());
            patch.setMetaCalls(summary.metaCalls());
            patch.setReflectionRounds(summary.reflectionRounds());
            patch.setReflectionVetoes(summary.reflectionVetoes());
            patch.setBudgetExtensions(summary.extensions());
            patch.setEnvelopeUsed(summary.stepsUsed());
            patch.setMetaDegraded(summary.degraded());
            patch.setManualReviewRequired(summary.manualReviewRequired());
            patch.setDelivered(summary.delivered());
            patch.setUpdatedAt(LocalDateTime.now());
            runMapper.updateById(patch);
        } catch (RuntimeException exception) {
            log.debug("回写元认知总结失败 runId={}: {}", runId, exception.getMessage());
        }
    }

    /** 统一发布入口；没有在线消费者时静默丢弃。 */
    private void publish(String runId, String stepId, PublicProgressEvent.Type type,
                         String displayName, String summary, Map<String, Object> details) {
        try {
            progressHub.publish(new PublicProgressEvent(runId, stepId, null, type,
                    AgentStepResult.Status.SUCCEEDED, displayName, summary, 0L,
                    new LinkedHashMap<>(details)));
        } catch (RuntimeException exception) {
            log.debug("发布元认知进度失败 runId={}: {}", runId, exception.getMessage());
        }
    }

    /** 公开摘要只放判断结果，不放推理。 */
    private static String summary(MetaAssessment assessment, double stopScore) {
        if (assessment == null) {
            return "自评不可用，已降级";
        }
        return "模式=" + assessment.mode() + "，缺口=" + assessment.blockingGaps().size()
                + "，stopScore=" + String.format("%.2f", stopScore);
    }

    /** 公开明细白名单内容。 */
    private static Map<String, Object> details(MetaAssessment assessment, MetaFeatures features,
                                               double stopScore) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("stopScore", stopScore);
        map.put("confidence", features.confidence());
        map.put("evidenceCoverage", features.evidenceCoverage());
        map.put("planCompletion", features.planCompletion());
        map.put("mode", assessment == null ? "" : assessment.mode());
        return map;
    }

    /** double 转 BigDecimal，便于 NUMERIC(4,3) 落库。 */
    private static BigDecimal decimal(double value) {
        return BigDecimal.valueOf(Math.max(0, Math.min(1, value)))
                .setScale(3, java.math.RoundingMode.HALF_UP);
    }

    /** Run 级元认知总结。 */
    public record MetaSummary(String stopReason, double stopScore, double confidenceRaw,
                              double confidenceCalibrated, int planVersion, int metaCalls,
                              int reflectionRounds, int reflectionVetoes, int extensions,
                              int stepsUsed, boolean degraded, boolean manualReviewRequired,
                              boolean delivered) {
    }
}
