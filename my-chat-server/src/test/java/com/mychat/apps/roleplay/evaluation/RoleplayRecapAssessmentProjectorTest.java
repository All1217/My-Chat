package com.mychat.apps.roleplay.evaluation;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.eval.AgentEvalAssessmentService;
import com.mychat.agent.eval.EvalDefinitions;
import com.mychat.apps.roleplay.entity.po.RoleplayEvaluation;
import com.mychat.apps.roleplay.entity.po.RoleplayEvaluationDimension;
import com.mychat.apps.roleplay.mapper.RoleplayEvaluationDimensionMapper;
import com.mychat.entity.po.AgentEvalAssessment;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 角色会话复盘投影：幂等映射维度/证据/flags/判定与人工复核标记。 */
class RoleplayRecapAssessmentProjectorTest {

    private AgentEvalAssessmentService assessments;
    private RoleplayEvaluationDimensionMapper dimensionMapper;
    private RoleplayRecapAssessmentProjector projector;

    @BeforeEach
    void setUp() {
        assessments = mock(AgentEvalAssessmentService.class);
        dimensionMapper = mock(RoleplayEvaluationDimensionMapper.class);
        when(assessments.record(any())).thenAnswer(invocation -> invocation.getArgument(0));
        projector = new RoleplayRecapAssessmentProjector(assessments, dimensionMapper,
                new ObjectMapper());
    }

    /** 成功复盘映射为 SESSION 业务评估：维度/证据/分数/tokens 入台账，PASS 不进复核。 */
    @Test
    void shouldProjectSuccessfulRecapAsSessionAssessment() {
        RoleplayEvaluation evaluation = evaluation("eval-1", "SUCCEEDED", "[]",
                new BigDecimal("4.10"));
        when(dimensionMapper.selectList(any())).thenReturn(List.of(
                dimension("eval-1", "knowledge_grounding", 5,
                        "[{\"quote\":\"设定原文\",\"messageIndex\":2,\"role\":\"assistant\",\"verified\":true,\"chunkId\":\"c1\"}]"),
                dimension("eval-1", "character_consistency", 4, "[]")));

        projector.project(evaluation, "sess-1");

        AgentEvalAssessment row = recorded();
        assertThat(row.getDefinitionId()).isEqualTo(EvalDefinitions.ROLEPLAY_RECAP);
        assertThat(row.getFamily()).isEqualTo("BUSINESS");
        assertThat(row.getScenario()).isEqualTo("ROLEPLAY");
        assertThat(row.getSubjectType()).isEqualTo("SESSION");
        assertThat(row.getSubjectId()).isEqualTo("sess-1");
        assertThat(row.getBusinessRef()).isEqualTo("sess-1");
        assertThat(row.getRunId()).isNull();
        assertThat(row.getEvalKind()).isEqualTo("BUSINESS");
        assertThat(row.getTriggerType()).isEqualTo("SESSION_END");
        assertThat(row.getEvaluatorType()).isEqualTo("LLM");
        assertThat(row.getEvaluatorModel()).isEqualTo("rp-model");
        assertThat(row.getRubricVersion()).isEqualTo("rp-eval-v2");
        assertThat(row.getVerdict()).isEqualTo("PASS");
        assertThat(row.getScore()).isEqualByComparingTo("4.10");
        assertThat(row.getDimensions()).hasSize(2);
        assertThat(row.getEvidence()).hasSize(1);
        assertThat(row.getEvidence().get(0).toString()).contains("knowledge_grounding",
                "设定原文", "verified=true");
        assertThat(row.getTokens()).isEqualTo(120);
        assertThat(row.getManualReviewRequired()).isFalse();
        assertThat(row.getReviewStatus()).isEqualTo("NONE");
        assertThat(row.getSourceType()).isEqualTo("ROLEPLAY_EVALUATION");
        assertThat(row.getSourceId()).isEqualTo("eval-1");
        assertThat(row.getAttributes()).containsEntry("evaluationId", "eval-1")
                .containsEntry("mappedFrom", "roleplay_evaluation");
        assertThat(row.getOccurredAt()).isNotNull();
    }

    /** 弱证据 WARN 进待复核；知识接地低分 FAIL 并带 flag。 */
    @Test
    void shouldMapWeakEvidenceToWarnAndLowGroundingToFail() {
        when(dimensionMapper.selectList(any())).thenReturn(List.of(
                dimension("eval-w", "knowledge_grounding", 4, "[]")));
        projector.project(evaluation("eval-w", "SUCCEEDED", "[\"WEAK_EVIDENCE\"]",
                new BigDecimal("3.20")), "sess-w");
        AgentEvalAssessment warn = recorded();
        assertThat(warn.getVerdict()).isEqualTo("WARN");
        assertThat(warn.getManualReviewRequired()).isTrue();
        assertThat(warn.getReviewStatus()).isEqualTo("PENDING");
        assertThat(warn.getFlags()).contains("WEAK_EVIDENCE");

        AgentEvalAssessmentService secondAssessments = mock(AgentEvalAssessmentService.class);
        when(secondAssessments.record(any())).thenAnswer(invocation -> invocation.getArgument(0));
        RoleplayRecapAssessmentProjector second = new RoleplayRecapAssessmentProjector(
                secondAssessments, dimensionMapper, new ObjectMapper());
        when(dimensionMapper.selectList(any())).thenReturn(List.of(
                dimension("eval-f", "knowledge_grounding", 2, "[]")));
        second.project(evaluation("eval-f", "SUCCEEDED", "[]", new BigDecimal("2.50")),
                "sess-f");
        ArgumentCaptor<AgentEvalAssessment> captor =
                ArgumentCaptor.forClass(AgentEvalAssessment.class);
        verify(secondAssessments).record(captor.capture());
        assertThat(captor.getValue().getVerdict()).isEqualTo("FAIL");
        assertThat(captor.getValue().getManualReviewRequired()).isTrue();
    }

    /** 未成功复盘不投影；异常不抛出（best-effort）。 */
    @Test
    void shouldSkipFailedEvaluation() {
        projector.project(evaluation("eval-p", "FAILED", "[]", null), "sess-p");
        verify(assessments, never()).record(any());
    }

    /** 捕获写入的台账行。 */
    private AgentEvalAssessment recorded() {
        ArgumentCaptor<AgentEvalAssessment> captor =
                ArgumentCaptor.forClass(AgentEvalAssessment.class);
        verify(assessments).record(captor.capture());
        return captor.getValue();
    }

    /** 构造复盘。 */
    private static RoleplayEvaluation evaluation(String id, String status, String flags,
                                                 BigDecimal overallScore) {
        RoleplayEvaluation evaluation = new RoleplayEvaluation();
        evaluation.setId(id);
        evaluation.setSessionId("sess-1");
        evaluation.setStatus(status);
        evaluation.setRubricVersion("rp-eval-v2");
        evaluation.setOverallScore(overallScore);
        evaluation.setOverallComment("整体不错");
        evaluation.setFlags(flags);
        evaluation.setModelName("rp-model");
        evaluation.setPromptTokens(100);
        evaluation.setCompletionTokens(20);
        evaluation.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        evaluation.setFinishedAt(LocalDateTime.now());
        return evaluation;
    }

    /** 构造维度行。 */
    private static RoleplayEvaluationDimension dimension(String evaluationId, String key,
                                                         int score, String evidence) {
        RoleplayEvaluationDimension dim = new RoleplayEvaluationDimension();
        dim.setEvaluationId(evaluationId);
        dim.setDimensionKey(key);
        dim.setScore(score);
        dim.setComment("说明");
        dim.setEvidence(evidence);
        dim.setVerified(true);
        return dim;
    }
}
