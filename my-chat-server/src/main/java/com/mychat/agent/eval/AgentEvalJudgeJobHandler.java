package com.mychat.agent.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.entity.po.AgentEvalIncident;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.entity.po.AsyncJob;
import com.mychat.job.JobHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * LLM judge 异步任务：加载 Run 事实 → 装配目标 → judge → 落台账；FAIL 生成质量事故。
 * <p>refId = runId；payload = {"definitionId":"..."}。
 */
@Component
public class AgentEvalJudgeJobHandler implements JobHandler {

    /** 任务类型。 */
    public static final String JOB_TYPE = "agent_eval_judge";
    private static final Logger log = LoggerFactory.getLogger(AgentEvalJudgeJobHandler.class);

    private final AgentRunRepository repository;
    private final AgentEvalJudgeService judgeService;
    private final EvaluationTargetAssembler targetAssembler;
    private final AgentEvalAssessmentService assessments;
    private final AgentEvalIncidentService incidents;
    private final AgentEvalProperties properties;
    private final ObjectMapper objectMapper;

    /** 注入运行仓库、judge、目标装配、台账、事故与配置。 */
    public AgentEvalJudgeJobHandler(AgentRunRepository repository,
                                    AgentEvalJudgeService judgeService,
                                    EvaluationTargetAssembler targetAssembler,
                                    AgentEvalAssessmentService assessments,
                                    AgentEvalIncidentService incidents,
                                    AgentEvalProperties properties,
                                    ObjectMapper objectMapper) {
        this.repository = repository;
        this.judgeService = judgeService;
        this.targetAssembler = targetAssembler;
        this.assessments = assessments;
        this.incidents = incidents;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /** 与 async_job.job_type 一致。 */
    @Override
    public String type() {
        return JOB_TYPE;
    }

    /** 执行评估；失败写 UNKNOWN 台账后抛出，让任务标记 FAILED。 */
    @Override
    public void execute(AsyncJob job) {
        String runId = job == null ? null : job.getRefId();
        String definitionId = parseDefinitionId(job == null ? null : job.getPayload());
        if (!StringUtils.hasText(runId) || !StringUtils.hasText(definitionId)) {
            throw new IllegalArgumentException("agent_eval_judge 缺少 refId(runId) 或 definitionId");
        }
        EvalDefinitions.require(definitionId);
        AgentRun run = repository.require(runId);
        if (run == null || !"SUCCEEDED".equals(run.getStatus())) {
            return;
        }
        List<AgentRunStep> steps = repository.listSteps(runId);
        EvaluationTargetAssembler.Target target =
                targetAssembler.assembleFromDb(run, steps, definitionId);
        try {
            AgentEvalJudgeService.JudgeResult result = judgeService.judge(definitionId, target.text());
            AgentEvalAssessment row = toRow(run, definitionId, target.chars(), result);
            if ("FAIL".equals(result.verdict())) {
                AgentEvalIncident incident = incidents.onQualityFailed(
                        run, definitionId, result.verdict(), result.summary());
                if (incident != null) {
                    row.setIncidentId(incident.getId());
                }
            }
            assessments.record(row);
        } catch (RuntimeException exception) {
            log.warn("judge 执行失败 runId={} definition={}: {}", runId, definitionId,
                    exception.getMessage());
            try {
                assessments.record(errorRow(run, definitionId, target.chars(), exception));
            } catch (RuntimeException nested) {
                log.warn("judge 失败台账写入失败 runId={}: {}", runId, nested.getMessage());
            }
            throw exception;
        }
    }

    /** 组装成功台账。 */
    private AgentEvalAssessment toRow(AgentRun run, String definitionId, int targetChars,
                                      AgentEvalJudgeService.JudgeResult result) {
        AgentEvalAssessment row = baseRow(run, definitionId, targetChars);
        row.setVerdict(result.verdict());
        row.setScore(result.score() == null ? null : BigDecimal.valueOf(result.score()));
        row.setDimensions(new ArrayList<>(result.dimensions()));
        row.setEvidence(new ArrayList<>(result.evidence()));
        row.setFlags(new ArrayList<>(result.flags()));
        row.setConfidence(result.confidence() == null ? null : BigDecimal.valueOf(result.confidence()));
        row.setRubricVersion(result.rubricVersion());
        row.setPromptHash(result.promptHash());
        row.setEvaluatorModel(result.model());
        row.setTokens(result.promptTokens() + result.completionTokens());
        row.setElapsedMs(result.elapsedMs());
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("summary", result.summary());
        attributes.put("targetChars", targetChars);
        attributes.put("judgeMode", "llm");
        attributes.put("promptTokens", result.promptTokens());
        attributes.put("completionTokens", result.completionTokens());
        row.setAttributes(attributes);
        boolean needsReview = AgentEvalVerdict.needsReview(result.verdict())
                || result.flags().contains("EVIDENCE_UNVERIFIED")
                || result.flags().contains("LOW_CONFIDENCE");
        String sampleReason = "POLICY";
        if (!needsReview && properties.getReviewSampleRate() > 0
                && Math.floorMod((run.getId() + ":" + definitionId).hashCode(), 100)
                < Math.round(properties.getReviewSampleRate() * 100)) {
            needsReview = true;
            sampleReason = "RANDOM_SAMPLE";
        }
        row.setManualReviewRequired(needsReview);
        row.setReviewStatus(needsReview ? "PENDING" : "NONE");
        row.setSampleReason(sampleReason);
        return row;
    }

    /** 组装 judge 异常台账（UNKNOWN + 人工复核）。 */
    private AgentEvalAssessment errorRow(AgentRun run, String definitionId, int targetChars,
                                         RuntimeException exception) {
        AgentEvalAssessment row = baseRow(run, definitionId, targetChars);
        row.setVerdict("UNKNOWN");
        row.setFlags(new ArrayList<>(List.of("JUDGE_FAILED")));
        row.setReviewStatus("PENDING");
        row.setManualReviewRequired(true);
        row.setSampleReason("POLICY");
        row.setErrorMessage(AgentEvalSanitizer.errorSummary(exception.getMessage()));
        row.setRubricVersion("unknown");
        row.setElapsedMs(0L);
        row.setTokens(0);
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("judgeMode", "llm");
        attributes.put("error", AgentEvalSanitizer.errorSummary(exception.getMessage()));
        attributes.put("targetChars", targetChars);
        row.setAttributes(attributes);
        return row;
    }

    /** 公共字段：RUN/QUALITY/SAMPLED/LLM。 */
    private AgentEvalAssessment baseRow(AgentRun run, String definitionId, int targetChars) {
        LocalDateTime now = LocalDateTime.now();
        AgentEvalAssessment row = new AgentEvalAssessment();
        row.setDefinitionId(definitionId);
        row.setFamily(EvalDefinitions.FAMILY_QUALITY);
        row.setScenario(run.getScenario());
        row.setSubjectType("RUN");
        row.setSubjectId(run.getId());
        row.setRunId(run.getId());
        row.setBusinessRef(run.getBusinessRef());
        row.setEvalKind("QUALITY");
        row.setTriggerType("SAMPLED");
        row.setEvaluatorType("LLM");
        row.setSourceType("RUN");
        row.setSourceId(run.getId());
        row.setOccurredAt(run.getCompletedAt() != null ? run.getCompletedAt() : now);
        row.setCreatedAt(now);
        row.setFinishedAt(now);
        row.setTokens(0);
        row.setElapsedMs(0L);
        return row;
    }

    /** 从 payload 解析 definitionId。 */
    private String parseDefinitionId(String payload) {
        if (!StringUtils.hasText(payload)) {
            return "";
        }
        try {
            Map<?, ?> map = objectMapper.readValue(payload, Map.class);
            Object value = map.get("definitionId");
            return value == null ? "" : String.valueOf(value).trim();
        } catch (Exception exception) {
            return "";
        }
    }
}
