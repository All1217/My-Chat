package com.mychat.agent.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.entity.po.AgentEvalIncident;
import com.mychat.entity.po.AgentRun;
import com.mychat.job.AsyncJobService;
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
 * Run 成功后的质量记录：确定性质量（全场景）+ 既有质量策略落账 + 抽样 LLM judge 入队。
 * <p>
 * 全部 fail-open：任何一步异常只告警，不影响 Run 终态与响应；LLM 评估异步执行，不阻塞回合。
 */
@Component
public class RunQualityRecorder {

    private static final Logger log = LoggerFactory.getLogger(RunQualityRecorder.class);

    private final AgentEvalAssessmentService assessments;
    private final AgentEvalSampler sampler;
    private final AgentEvalIncidentService incidents;
    private final AgentRunRepository repository;
    private final AsyncJobService asyncJobService;
    private final AgentEvalProperties properties;
    private final ObjectMapper objectMapper;

    /** 注入台账、采样、事故、运行仓库、异步任务与配置。 */
    public RunQualityRecorder(AgentEvalAssessmentService assessments,
                              AgentEvalSampler sampler,
                              AgentEvalIncidentService incidents,
                              AgentRunRepository repository,
                              AsyncJobService asyncJobService,
                              AgentEvalProperties properties,
                              ObjectMapper objectMapper) {
        this.assessments = assessments;
        this.sampler = sampler;
        this.incidents = incidents;
        this.repository = repository;
        this.asyncJobService = asyncJobService;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    /** 记录一次成功 Run 的评估（确定性 + 策略 + 抽样 judge）。 */
    public void recordRun(AgentRunRequest request, AgentScenarioProfile profile,
                          AgentRunResult result) {
        if (!properties.isEnabled() || request == null || profile == null || result == null
                || result.status() != AgentRunResult.Status.SUCCEEDED) {
            return;
        }
        String runId = request.context().runId();
        try {
            recordDeterministic(request, profile, result);
        } catch (RuntimeException exception) {
            log.warn("写入确定性质量失败 runId={}: {}", runId, exception.getMessage());
        }
        try {
            recordPolicy(request, profile, result);
        } catch (RuntimeException exception) {
            log.warn("写入质量策略台账失败 runId={}: {}", runId, exception.getMessage());
        }
        try {
            recordJudge(request, profile, result);
        } catch (RuntimeException exception) {
            log.warn("提交 judge 失败 runId={}: {}", runId, exception.getMessage());
        }
    }

    /** 确定性质量：契约/交付/守卫/引用/ROLEPLAY 接地事实，0 token。 */
    private void recordDeterministic(AgentRunRequest request, AgentScenarioProfile profile,
                                     AgentRunResult result) {
        List<AgentStepResult> steps = result.steps();
        boolean contractViolated = false;
        boolean guardrailHit = false;
        boolean citationsPresent = false;
        int citationsCount = 0;
        int knowledgeHits = 0;
        int loreHits = 0;
        int filteredCount = 0;
        int guardHits = 0;
        for (AgentStepResult step : steps) {
            if (step == null) {
                continue;
            }
            Map<String, Object> meta = step.metadata();
            if ("VIOLATED".equals(String.valueOf(meta.get("outputContract")))) {
                contractViolated = true;
            }
            if (hasText(str(meta.get("guardrailRule")))) {
                guardrailHit = true;
                guardHits++;
            }
            knowledgeHits = Math.max(knowledgeHits, number(meta.get("groundingKnowledgeHits")));
            loreHits = Math.max(loreHits, number(meta.get("groundingLoreHits")));
            filteredCount = Math.max(filteredCount, number(meta.get("groundingFilteredCount")));
            Object citations = meta.get("citations");
            if (citations instanceof List<?> list && !list.isEmpty()) {
                citationsPresent = true;
                citationsCount += list.size();
            }
        }
        boolean deliverable = hasText(result.output()) || steps.stream()
                .anyMatch(step -> step != null
                        && step.status() == AgentStepResult.Status.SUCCEEDED
                        && hasText(step.observation()));
        boolean hardFail = contractViolated || !deliverable;
        boolean softWarn = guardrailHit;
        String verdict = AgentEvalVerdict.deterministicVerdict(hardFail, softWarn);
        List<Map<String, Object>> dimensions = new ArrayList<>();
        dimensions.add(metric("contract_passed", "契约通过", contractViolated ? 0 : 1));
        dimensions.add(metric("guardrail_hit", "守卫命中", guardrailHit ? 1 : 0));
        dimensions.add(metric("deliverable_present", "交付非空", deliverable ? 1 : 0));
        Integer citationValid = null;
        if (citationsPresent) {
            citationValid = 1;
        } else if (profile.scenarioId() == com.mychat.agent.api.AgentScenarioId.ROLEPLAY) {
            citationValid = 0;
        }
        dimensions.add(metric("citation_valid", "引用有效", citationValid));
        List<String> flags = new ArrayList<>();
        if (contractViolated) {
            flags.add("CONTRACT_VIOLATED");
        }
        if (!deliverable) {
            flags.add("NO_DELIVERABLE");
        }
        if (guardrailHit) {
            flags.add("GUARDRAIL_HIT");
        }
        Map<String, Object> grounding = new LinkedHashMap<>();
        grounding.put("knowledgeHits", knowledgeHits);
        grounding.put("loreHits", loreHits);
        grounding.put("filteredCount", filteredCount);
        grounding.put("citationsCount", citationsCount);
        grounding.put("guardrailHits", guardHits);
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("grounding", grounding);
        attributes.put("stepCount", steps.size());
        AgentEvalAssessment row = baseRow(request, profile, result, EvalDefinitions.QUALITY_DETERMINISTIC,
                "DETERMINISTIC", "RULE");
        row.setVerdict(verdict);
        row.setDimensions(new ArrayList<>(dimensions));
        row.setFlags(new ArrayList<>(flags));
        row.setAttributes(attributes);
        row.setSampleReason("DETERMINISTIC");
        boolean needsReview = AgentEvalVerdict.needsReview(verdict);
        row.setManualReviewRequired(needsReview);
        row.setReviewStatus(needsReview ? "PENDING" : "NONE");
        assessments.record(row);
    }

    /** 既有质量策略（score-review / explicit-rubric）落账。 */
    private void recordPolicy(AgentRunRequest request, AgentScenarioProfile profile,
                              AgentRunResult result) {
        String policy = profile.qualityPolicy();
        String definitionId;
        if ("score-review".equals(policy)) {
            definitionId = EvalDefinitions.QUALITY_SCORE_REVIEW;
        } else if ("explicit-rubric".equals(policy)) {
            definitionId = EvalDefinitions.QUALITY_EXPLICIT_RUBRIC;
        } else {
            return;
        }
        Map<String, Object> metrics = result.metrics();
        if (Boolean.TRUE.equals(metrics.get("qualitySkipped"))) {
            recordSkip(request, profile, result, definitionId, "缺少明确 rubric 或评估器未返回");
            return;
        }
        if (!metrics.containsKey("qualityPassed") && !metrics.containsKey("qualityScore")) {
            recordSkip(request, profile, result, definitionId, "质量策略未产出结果");
            return;
        }
        boolean passed = Boolean.TRUE.equals(metrics.get("qualityPassed"));
        Double score = metrics.get("qualityScore") instanceof Number number
                ? number.doubleValue() : null;
        boolean scoreReview = EvalDefinitions.QUALITY_SCORE_REVIEW.equals(definitionId);
        String verdict = scoreReview
                ? AgentEvalVerdict.scoreVerdict(score == null ? 0 : score, 80.0, passed, false)
                : (passed ? "PASS" : "FAIL");
        String feedback = AgentEvalSanitizer.truncate(str(metrics.get("qualityFeedback")), 500);
        boolean manual = Boolean.TRUE.equals(metrics.get("manualReviewRequired"))
                || AgentEvalVerdict.needsReview(verdict);
        AgentEvalAssessment row = baseRow(request, profile, result, definitionId, "QUALITY", "LLM");
        row.setVerdict(verdict);
        row.setScore(score == null ? null : BigDecimal.valueOf(score));
        List<Map<String, Object>> dimensions = new ArrayList<>();
        Map<String, Object> dim = new LinkedHashMap<>();
        dim.put("key", "overall");
        dim.put("label", scoreReview ? "综合评分" : "业务 rubric 评分");
        dim.put("score", score);
        dim.put("max", scoreReview ? 100 : null);
        dim.put("comment", feedback);
        dimensions.add(dim);
        row.setDimensions(new ArrayList<>(dimensions));
        row.setEvaluatorModel(str(metrics.get("qualityEvaluatorModel")));
        row.setRubricVersion(hasText(str(metrics.get("qualityRubricVersion")))
                ? str(metrics.get("qualityRubricVersion")) : "v1");
        row.setTokens(number(metrics.get("qualityPromptTokens"))
                + number(metrics.get("qualityCompletionTokens")));
        row.setElapsedMs((long) number(metrics.get("qualityElapsedMs")));
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("feedback", feedback);
        attributes.put("policy", policy);
        attributes.put("rubricSha256", str(metrics.get("qualityRubricSha256")));
        row.setAttributes(attributes);
        List<String> flags = new ArrayList<>();
        if (manual) {
            flags.add("MANUAL_REVIEW_REQUIRED");
        }
        row.setFlags(new ArrayList<>(flags));
        row.setSampleReason("POLICY");
        row.setManualReviewRequired(manual);
        row.setReviewStatus(manual ? "PENDING" : "NONE");
        AgentEvalAssessment saved = assessments.record(row);
        if ("FAIL".equals(verdict)) {
            AgentRun run = safeRun(request.context().runId());
            AgentEvalIncident incident = incidents.onQualityFailed(run, definitionId, verdict, feedback);
            if (incident != null && saved != null) {
                saved.setIncidentId(incident.getId());
                assessments.record(saved);
            }
        }
    }

    /** 抽样 judge：命中则异步入队；未命中/超预算/关闭写 SKIPPED 原因。 */
    private void recordJudge(AgentRunRequest request, AgentScenarioProfile profile,
                             AgentRunResult result) {
        com.mychat.agent.api.AgentScenarioId scenario = profile.scenarioId();
        String judgeDefinition;
        if (scenario == com.mychat.agent.api.AgentScenarioId.PAPER_WAREHOUSE_ANALYST) {
            judgeDefinition = EvalDefinitions.QUALITY_WAREHOUSE;
        } else if (scenario == com.mychat.agent.api.AgentScenarioId.MAIN_CHAT) {
            judgeDefinition = EvalDefinitions.QUALITY_MAIN_CHAT;
        } else {
            return;
        }
        String runId = request.context().runId();
        AgentEvalSampler.Decision decision = sampler.decide(scenario, runId);
        if (!decision.judge()) {
            recordSkip(request, profile, result, judgeDefinition, decision.reason());
            return;
        }
        try {
            String payload = "{\"definitionId\":\"" + judgeDefinition + "\"}";
            asyncJobService.submit(AgentEvalJudgeJobHandler.JOB_TYPE,
                    "Agent 评估 " + scenario.name() + " " + runId, runId, payload, false);
        } catch (RuntimeException exception) {
            log.warn("提交 judge 异步任务失败 runId={}: {}", runId, exception.getMessage());
            recordSkip(request, profile, result, judgeDefinition, "JUDGE_SUBMIT_FAILED");
        }
    }

    /** 写一条 SKIPPED 行（带原因）。 */
    private void recordSkip(AgentRunRequest request, AgentScenarioProfile profile,
                            AgentRunResult result, String definitionId, String reason) {
        String runId = request.context().runId();
        if (assessments.findSource(definitionId, "RUN", runId, "RUN", runId) != null) {
            return;
        }
        AgentEvalAssessment row = baseRow(request, profile, result, definitionId,
                "DETERMINISTIC", "RULE");
        row.setVerdict("SKIPPED");
        row.setSkipReason(AgentEvalSanitizer.truncate(reason, 200));
        row.setSampleReason(reason);
        row.setManualReviewRequired(false);
        row.setReviewStatus("NONE");
        assessments.record(row);
    }

    /** 公共字段。 */
    private AgentEvalAssessment baseRow(AgentRunRequest request, AgentScenarioProfile profile,
                                        AgentRunResult result, String definitionId,
                                        String evalKind, String evaluatorType) {
        LocalDateTime now = LocalDateTime.now();
        AgentEvalAssessment row = new AgentEvalAssessment();
        row.setDefinitionId(definitionId);
        row.setFamily(EvalDefinitions.FAMILY_QUALITY);
        row.setScenario(profile.scenarioId().name());
        row.setSubjectType("RUN");
        row.setSubjectId(request.context().runId());
        row.setRunId(request.context().runId());
        row.setBusinessRef(request.context().businessRef());
        row.setEvalKind(evalKind);
        row.setTriggerType("ONLINE");
        row.setEvaluatorType(evaluatorType);
        row.setSourceType("RUN");
        row.setSourceId(request.context().runId());
        row.setOccurredAt(now);
        row.setCreatedAt(now);
        row.setFinishedAt(now);
        row.setTokens(0);
        row.setElapsedMs(0L);
        return row;
    }

    /** 指标维度行。 */
    private static Map<String, Object> metric(String key, String label, Object value) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("key", key);
        out.put("label", label);
        out.put("value", value);
        return out;
    }

    /** 安全读取 Run，失败返回 null。 */
    private AgentRun safeRun(String runId) {
        try {
            return repository.require(runId);
        } catch (RuntimeException exception) {
            return null;
        }
    }

    /** 字符串安全转换。 */
    private static String str(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    /** 是否非空文本。 */
    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    /** 安全读取整数。 */
    private static int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
