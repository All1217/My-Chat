package com.mychat.agent.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.entity.po.AgentEvalIncident;
import com.mychat.entity.po.AgentRun;
import com.mychat.job.AsyncJobService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 成功 Run 质量记录：确定性/角色扮演接地、策略落账、judge 抽样/跳过与质量事故。 */
class RunQualityRecorderTest {

    private AgentEvalAssessmentService assessments;
    private AgentEvalSampler sampler;
    private AgentEvalIncidentService incidents;
    private AgentRunRepository repository;
    private AsyncJobService asyncJobService;
    private AgentEvalProperties properties;
    private RunQualityRecorder recorder;

    @BeforeEach
    void setUp() {
        assessments = mock(AgentEvalAssessmentService.class);
        sampler = mock(AgentEvalSampler.class);
        incidents = mock(AgentEvalIncidentService.class);
        repository = mock(AgentRunRepository.class);
        asyncJobService = mock(AsyncJobService.class);
        properties = new AgentEvalProperties();
        when(assessments.record(any())).thenAnswer(invocation -> invocation.getArgument(0));
        recorder = new RunQualityRecorder(assessments, sampler, incidents, repository,
                asyncJobService, properties, new ObjectMapper());
    }

    /** 角色扮演：确定性质量携带每 Run 接地事实与引用。 */
    @Test
    void shouldRecordDeterministicRoleplayGrounding() {
        AgentRunRequest request = request("run-rp", AgentScenarioId.ROLEPLAY, "sess-1");
        AgentRunResult result = result(Map.of(), step("roleplay", "hi", Map.of(
                "citations", List.of(Map.of("filename", "a.md", "chunkId", "c1")),
                "groundingKnowledgeHits", 2, "groundingLoreHits", 1,
                "groundingFilteredCount", 3, "toolCalls", 0)));

        recorder.recordRun(request, profile(AgentScenarioId.ROLEPLAY, "none"), result);

        List<AgentEvalAssessment> rows = recorded();
        assertThat(rows).hasSize(1);
        AgentEvalAssessment row = rows.get(0);
        assertThat(row.getDefinitionId()).isEqualTo(EvalDefinitions.QUALITY_DETERMINISTIC);
        assertThat(row.getScenario()).isEqualTo("ROLEPLAY");
        assertThat(row.getSubjectType()).isEqualTo("RUN");
        assertThat(row.getSubjectId()).isEqualTo("run-rp");
        assertThat(row.getBusinessRef()).isEqualTo("sess-1");
        assertThat(row.getVerdict()).isEqualTo("PASS");
        assertThat(row.getReviewStatus()).isEqualTo("NONE");
        assertThat(row.getTokens()).isZero();
        assertThat(row.getAttributes()).containsKey("grounding");
        @SuppressWarnings("unchecked")
        Map<String, Object> grounding = (Map<String, Object>) row.getAttributes().get("grounding");
        assertThat(grounding).containsEntry("knowledgeHits", 2).containsEntry("loreHits", 1)
                .containsEntry("filteredCount", 3).containsEntry("citationsCount", 1);
        assertThat(row.getDimensions().toString()).contains("citation_valid");
        verifyNoInteractions(sampler, asyncJobService);
    }

    /** 票仓分析：命中采样时异步入队 judge，不阻塞 Run。 */
    @Test
    void shouldSubmitWarehouseJudgeJob() {
        AgentRunRequest request = request("run-w", AgentScenarioId.PAPER_WAREHOUSE_ANALYST, null);
        AgentRunResult result = result(Map.of(), step("analyze", "结论", Map.of()));
        when(sampler.decide(AgentScenarioId.PAPER_WAREHOUSE_ANALYST, "run-w"))
                .thenReturn(new AgentEvalSampler.Decision(true, "WAREHOUSE_ALL", "SAMPLED"));

        recorder.recordRun(request, profile(AgentScenarioId.PAPER_WAREHOUSE_ANALYST, "none"),
                result);

        assertThat(recorded()).extracting(AgentEvalAssessment::getDefinitionId)
                .containsExactly(EvalDefinitions.QUALITY_DETERMINISTIC);
        verify(asyncJobService).submit(eq(AgentEvalJudgeJobHandler.JOB_TYPE), anyString(),
                eq("run-w"), contains(EvalDefinitions.QUALITY_WAREHOUSE), eq(false));
    }

    /** 未命中/超预算：写 SKIPPED 原因，保证未评估有解释。 */
    @Test
    void shouldRecordSkippedWhenJudgeNotSampled() {
        AgentRunRequest request = request("run-w", AgentScenarioId.PAPER_WAREHOUSE_ANALYST, null);
        AgentRunResult result = result(Map.of(), step("analyze", "结论", Map.of()));
        when(sampler.decide(AgentScenarioId.PAPER_WAREHOUSE_ANALYST, "run-w"))
                .thenReturn(new AgentEvalSampler.Decision(false, "WEEKLY_CAP", "ONLINE"));
        when(assessments.findSource(anyString(), anyString(), anyString(), anyString(),
                anyString())).thenReturn(null);

        recorder.recordRun(request, profile(AgentScenarioId.PAPER_WAREHOUSE_ANALYST, "none"),
                result);

        List<AgentEvalAssessment> rows = recorded();
        AgentEvalAssessment skipped = rows.stream()
                .filter(row -> EvalDefinitions.QUALITY_WAREHOUSE.equals(row.getDefinitionId()))
                .findFirst().orElseThrow();
        assertThat(skipped.getVerdict()).isEqualTo("SKIPPED");
        assertThat(skipped.getSkipReason()).isEqualTo("WEEKLY_CAP");
        assertThat(rows).hasSize(2);
        verify(asyncJobService, never()).submit(anyString(), anyString(), anyString(),
                anyString(), eq(false));
    }

    /** 既有 score-review 策略落账；FAIL 生成质量事故并回填 incidentId。 */
    @Test
    void shouldMapScoreReviewPolicyAndCreateQualityIncident() {
        AgentRunRequest request = request("run-t", AgentScenarioId.PAPER_TRADER, "batch-1");
        AgentRunResult result = result(Map.of(
                "qualityPassed", false, "qualityScore", 55, "qualityFeedback", "证据不足",
                "qualityEvaluatorModel", "eval-model", "qualityPromptTokens", 10,
                "qualityCompletionTokens", 5, "qualityElapsedMs", 100,
                "qualityRubricVersion", "score-review-v2"), step("trade", "decisions", Map.of()));
        AgentRun run = new AgentRun();
        run.setId("run-t");
        run.setScenario("PAPER_TRADER");
        run.setStatus("SUCCEEDED");
        when(repository.require("run-t")).thenReturn(run);
        AgentEvalIncident incident = new AgentEvalIncident();
        incident.setId("inc-q1");
        when(incidents.onQualityFailed(eq(run), eq(EvalDefinitions.QUALITY_SCORE_REVIEW),
                eq("FAIL"), eq("证据不足"))).thenReturn(incident);

        recorder.recordRun(request, profile(AgentScenarioId.PAPER_TRADER, "score-review"),
                result);

        List<AgentEvalAssessment> rows = recorded();
        AgentEvalAssessment policy = rows.stream()
                .filter(row -> EvalDefinitions.QUALITY_SCORE_REVIEW.equals(row.getDefinitionId()))
                .findFirst().orElseThrow();
        assertThat(policy.getVerdict()).isEqualTo("FAIL");
        assertThat(policy.getScore()).isEqualByComparingTo("55");
        assertThat(policy.getTokens()).isEqualTo(15);
        assertThat(policy.getElapsedMs()).isEqualTo(100L);
        assertThat(policy.getEvaluatorModel()).isEqualTo("eval-model");
        assertThat(policy.getRubricVersion()).isEqualTo("score-review-v2");
        assertThat(policy.getManualReviewRequired()).isTrue();
        assertThat(policy.getReviewStatus()).isEqualTo("PENDING");
        assertThat(policy.getIncidentId()).isEqualTo("inc-q1");
        assertThat(policy.getAttributes()).containsEntry("feedback", "证据不足");
        verify(incidents).onQualityFailed(eq(run), eq(EvalDefinitions.QUALITY_SCORE_REVIEW),
                eq("FAIL"), eq("证据不足"));
    }

    /** 策略跳过（缺 rubric）：写 SKIPPED 行并记录原因。 */
    @Test
    void shouldRecordSkippedForPolicyWithoutRubric() {
        AgentRunRequest request = request("run-r", AgentScenarioId.PAPER_RESEARCH, null);
        AgentRunResult result = result(Map.of("qualitySkipped", true), step("research", "报告",
                Map.of()));

        recorder.recordRun(request, profile(AgentScenarioId.PAPER_RESEARCH, "explicit-rubric"),
                result);

        AgentEvalAssessment skipped = recorded().stream()
                .filter(row -> EvalDefinitions.QUALITY_EXPLICIT_RUBRIC.equals(row.getDefinitionId()))
                .findFirst().orElseThrow();
        assertThat(skipped.getVerdict()).isEqualTo("SKIPPED");
        assertThat(skipped.getSkipReason()).contains("rubric");
    }

    /** 关闭评估时完全短路。 */
    @Test
    void shouldShortCircuitWhenDisabled() {
        properties.setEnabled(false);
        recorder.recordRun(request("run-x", AgentScenarioId.MAIN_CHAT, null),
                profile(AgentScenarioId.MAIN_CHAT, "none"),
                result(Map.of(), step("chat", "回答", Map.of())));

        verifyNoInteractions(assessments, sampler, incidents, repository, asyncJobService);
    }

    /** 收集写入台账的行（按每次 record 调用的入参）。 */
    private List<AgentEvalAssessment> recorded() {
        ArgumentCaptor<AgentEvalAssessment> captor =
                ArgumentCaptor.forClass(AgentEvalAssessment.class);
        verify(assessments, atLeastOnce()).record(captor.capture());
        return new ArrayList<>(captor.getAllValues());
    }

    /** 构造请求。 */
    private static AgentRunRequest request(String runId, AgentScenarioId scenario,
                                           String businessRef) {
        AgentRunContext context = new AgentRunContext(runId, scenario, "conv-1", "user",
                null, null, businessRef, Map.of());
        return new AgentRunRequest("goal", context, Map.of());
    }

    /** 构造 12 参 Profile。 */
    private static AgentScenarioProfile profile(AgentScenarioId scenario, String qualityPolicy) {
        return new AgentScenarioProfile(scenario, "test", Set.of("roleplay", "general"),
                Set.of(), 4, 4, "text", "direct", "single", "none", "none", qualityPolicy);
    }

    /** 构造成功结果。 */
    private static AgentRunResult result(Map<String, Object> metrics, AgentStepResult... steps) {
        return new AgentRunResult(AgentRunResult.Status.SUCCEEDED, "done", List.of(steps),
                null, metrics);
    }

    /** 构造成功步骤。 */
    private static AgentStepResult step(String actionId, String observation,
                                        Map<String, Object> metadata) {
        return new AgentStepResult(1, actionId, AgentStepResult.Status.SUCCEEDED,
                observation, null, metadata);
    }
}
