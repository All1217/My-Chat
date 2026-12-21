package com.mychat.agent.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.entity.po.AgentEvalIncident;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AsyncJob;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Judge 异步任务：成功台账、FAIL 事故、异常落 UNKNOWN 并抛出。 */
class AgentEvalJudgeJobHandlerTest {

    private AgentRunRepository repository;
    private AgentEvalJudgeService judgeService;
    private EvaluationTargetAssembler targetAssembler;
    private AgentEvalAssessmentService assessments;
    private AgentEvalIncidentService incidents;
    private AgentEvalProperties properties;
    private AgentEvalJudgeJobHandler handler;
    private AgentRun run;

    @BeforeEach
    void setUp() {
        repository = mock(AgentRunRepository.class);
        judgeService = mock(AgentEvalJudgeService.class);
        targetAssembler = mock(EvaluationTargetAssembler.class);
        assessments = mock(AgentEvalAssessmentService.class);
        incidents = mock(AgentEvalIncidentService.class);
        properties = new AgentEvalProperties();
        run = new AgentRun();
        run.setId("run-1");
        run.setScenario("PAPER_WAREHOUSE_ANALYST");
        run.setStatus("SUCCEEDED");
        run.setBusinessRef("batch-1");
        run.setCompletedAt(LocalDateTime.now().minusMinutes(1));
        when(repository.require("run-1")).thenReturn(run);
        when(repository.listSteps("run-1")).thenReturn(List.of());
        when(targetAssembler.assembleFromDb(eq(run), any(), eq(EvalDefinitions.QUALITY_WAREHOUSE)))
                .thenReturn(new EvaluationTargetAssembler.Target("material", 8));
        when(assessments.record(any())).thenAnswer(invocation -> invocation.getArgument(0));
        handler = new AgentEvalJudgeJobHandler(repository, judgeService, targetAssembler,
                assessments, incidents, properties, new ObjectMapper());
    }

    /** 成功 judge：落全字段；WARN/证据未验证触发人工复核；不建事故。 */
    @Test
    void shouldRecordAssessmentFromJudgeResult() {
        when(judgeService.judge(EvalDefinitions.QUALITY_WAREHOUSE, "material"))
                .thenReturn(new AgentEvalJudgeService.JudgeResult(
                        "WARN", 3.5, List.of(Map.of("key", "evidence_consistency")),
                        List.of(Map.of("quote", "x", "verified", true)),
                        List.of("EVIDENCE_UNVERIFIED"), "证据略弱", 0.4, "judge-model",
                        100, 20, 500L, "warehouse-quality-v1", "hash-1"));

        handler.execute(job("run-1", EvalDefinitions.QUALITY_WAREHOUSE));

        AgentEvalAssessment row = recorded();
        assertThat(row.getDefinitionId()).isEqualTo(EvalDefinitions.QUALITY_WAREHOUSE);
        assertThat(row.getFamily()).isEqualTo("QUALITY");
        assertThat(row.getScenario()).isEqualTo("PAPER_WAREHOUSE_ANALYST");
        assertThat(row.getSubjectType()).isEqualTo("RUN");
        assertThat(row.getSubjectId()).isEqualTo("run-1");
        assertThat(row.getRunId()).isEqualTo("run-1");
        assertThat(row.getBusinessRef()).isEqualTo("batch-1");
        assertThat(row.getEvalKind()).isEqualTo("QUALITY");
        assertThat(row.getTriggerType()).isEqualTo("SAMPLED");
        assertThat(row.getEvaluatorType()).isEqualTo("LLM");
        assertThat(row.getEvaluatorModel()).isEqualTo("judge-model");
        assertThat(row.getRubricVersion()).isEqualTo("warehouse-quality-v1");
        assertThat(row.getPromptHash()).isEqualTo("hash-1");
        assertThat(row.getVerdict()).isEqualTo("WARN");
        assertThat(row.getScore()).isEqualByComparingTo("3.5");
        assertThat(row.getTokens()).isEqualTo(120);
        assertThat(row.getElapsedMs()).isEqualTo(500L);
        assertThat(row.getConfidence()).isEqualByComparingTo("0.4");
        assertThat(row.getManualReviewRequired()).isTrue();
        assertThat(row.getReviewStatus()).isEqualTo("PENDING");
        assertThat(row.getSampleReason()).isEqualTo("POLICY");
        assertThat(row.getFlags()).containsExactly("EVIDENCE_UNVERIFIED");
        assertThat(row.getAttributes()).containsEntry("summary", "证据略弱")
                .containsEntry("targetChars", 8);
        verify(incidents, never()).onQualityFailed(any(), anyString(), anyString(), anyString());
    }

    /** FAIL：创建质量事故并把 incidentId 写回台账。 */
    @Test
    void shouldLinkQualityIncidentOnFail() {
        when(judgeService.judge(EvalDefinitions.QUALITY_WAREHOUSE, "material"))
                .thenReturn(new AgentEvalJudgeService.JudgeResult(
                        "FAIL", 2.0, List.of(), List.of(), List.of(), "不达标", 0.9,
                        "judge-model", 50, 10, 300L, "warehouse-quality-v1", "hash-2"));
        AgentEvalIncident incident = new AgentEvalIncident();
        incident.setId("inc-q9");
        when(incidents.onQualityFailed(run, EvalDefinitions.QUALITY_WAREHOUSE, "FAIL", "不达标"))
                .thenReturn(incident);

        handler.execute(job("run-1", EvalDefinitions.QUALITY_WAREHOUSE));

        AgentEvalAssessment row = recorded();
        assertThat(row.getIncidentId()).isEqualTo("inc-q9");
        assertThat(row.getVerdict()).isEqualTo("FAIL");
        assertThat(row.getManualReviewRequired()).isTrue();
        verify(incidents).onQualityFailed(run, EvalDefinitions.QUALITY_WAREHOUSE, "FAIL", "不达标");
    }

    /** judge 异常：写 UNKNOWN/人工复核台账，再把异常抛给任务调度器标 FAILED。 */
    @Test
    void shouldRecordUnknownAndRethrowOnJudgeFailure() {
        when(judgeService.judge(EvalDefinitions.QUALITY_WAREHOUSE, "material"))
                .thenThrow(new IllegalStateException("judge 返回空内容"));

        assertThatThrownBy(() -> handler.execute(job("run-1", EvalDefinitions.QUALITY_WAREHOUSE)))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("judge 返回空内容");

        AgentEvalAssessment row = recorded();
        assertThat(row.getVerdict()).isEqualTo("UNKNOWN");
        assertThat(row.getFlags()).containsExactly("JUDGE_FAILED");
        assertThat(row.getManualReviewRequired()).isTrue();
        assertThat(row.getReviewStatus()).isEqualTo("PENDING");
        assertThat(row.getErrorMessage()).contains("judge 返回空内容");
    }

    /** 非成功 Run 不评估。 */
    @Test
    void shouldSkipNonSucceededRun() {
        run.setStatus("FAILED");
        handler.execute(job("run-1", EvalDefinitions.QUALITY_WAREHOUSE));
        verify(assessments, never()).record(any());
        verify(judgeService, never()).judge(anyString(), anyString());
    }

    /** 构造异步任务。 */
    private static AsyncJob job(String runId, String definitionId) {
        AsyncJob job = new AsyncJob();
        job.setRefId(runId);
        job.setPayload("{\"definitionId\":\"" + definitionId + "\"}");
        return job;
    }

    /** 捕获写入台账的行。 */
    private AgentEvalAssessment recorded() {
        ArgumentCaptor<AgentEvalAssessment> captor =
                ArgumentCaptor.forClass(AgentEvalAssessment.class);
        verify(assessments).record(captor.capture());
        return captor.getValue();
    }
}
