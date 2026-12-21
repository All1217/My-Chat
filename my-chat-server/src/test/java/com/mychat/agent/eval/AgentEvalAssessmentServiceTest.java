package com.mychat.agent.eval;

import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.mapper.AgentEvalAssessmentMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 评估台账：幂等写入、人工复核不覆盖机评、最新质量选取与复核统计。 */
class AgentEvalAssessmentServiceTest {

    private AgentEvalAssessmentMapper mapper;
    private AgentEvalAssessmentService service;

    @BeforeEach
    void setUp() {
        mapper = mock(AgentEvalAssessmentMapper.class);
        service = new AgentEvalAssessmentService(mapper);
    }

    /** 新记录补默认值并插入。 */
    @Test
    void shouldInsertWithDefaults() {
        when(mapper.selectList(any())).thenReturn(List.of());
        AgentEvalAssessment row = new AgentEvalAssessment();
        row.setDefinitionId(EvalDefinitions.QUALITY_DETERMINISTIC);
        row.setSubjectType("RUN");
        row.setSubjectId("run-1");
        row.setSourceType("RUN");
        row.setSourceId("run-1");
        row.setVerdict("PASS");

        AgentEvalAssessment saved = service.record(row);

        ArgumentCaptor<AgentEvalAssessment> captor = ArgumentCaptor.forClass(AgentEvalAssessment.class);
        verify(mapper).insert(captor.capture());
        assertThat(saved).isSameAs(row);
        assertThat(saved.getId()).startsWith("as-");
        assertThat(saved.getOccurredAt()).isNotNull();
        assertThat(saved.getCreatedAt()).isNotNull();
        assertThat(saved.getFinishedAt()).isNotNull();
        assertThat(saved.getReviewStatus()).isEqualTo("NONE");
        assertThat(saved.getManualReviewRequired()).isFalse();
        assertThat(saved.getTokens()).isZero();
        assertThat(saved.getElapsedMs()).isZero();
    }

    /** 同来源重写机评字段，但保留人工复核列与 ID。 */
    @Test
    void shouldUpsertAndPreserveHumanReviewColumns() {
        LocalDateTime created = LocalDateTime.now().minusDays(1);
        AgentEvalAssessment existing = new AgentEvalAssessment();
        existing.setId("as-1");
        existing.setCreatedAt(created);
        existing.setReviewStatus("DONE");
        existing.setHumanVerdict("PASS");
        existing.setHumanNote("人工确认");
        existing.setReviewedBy("local");
        existing.setReviewedAt(LocalDateTime.now().minusHours(1));
        when(mapper.selectList(any())).thenReturn(List.of(existing));

        AgentEvalAssessment row = new AgentEvalAssessment();
        row.setDefinitionId(EvalDefinitions.QUALITY_MAIN_CHAT);
        row.setSubjectType("RUN");
        row.setSubjectId("run-1");
        row.setSourceType("RUN");
        row.setSourceId("run-1");
        row.setVerdict("FAIL");
        row.setReviewStatus("PENDING");
        row.setManualReviewRequired(true);
        row.setOccurredAt(LocalDateTime.now());

        AgentEvalAssessment saved = service.record(row);

        ArgumentCaptor<AgentEvalAssessment> captor = ArgumentCaptor.forClass(AgentEvalAssessment.class);
        verify(mapper).updateById(captor.capture());
        verify(mapper, never()).insert(any(AgentEvalAssessment.class));
        assertThat(saved.getId()).isEqualTo("as-1");
        assertThat(saved.getVerdict()).isEqualTo("FAIL");
        assertThat(saved.getCreatedAt()).isEqualTo(created);
        assertThat(saved.getHumanVerdict()).isEqualTo("PASS");
        assertThat(saved.getHumanNote()).isEqualTo("人工确认");
        assertThat(saved.getReviewStatus()).isEqualTo("DONE");
    }

    /** 人工复核只写 human_* / review 状态，不改机评；非法结论拒绝。 */
    @Test
    void shouldReviewWithoutOverwritingMachineVerdict() {
        AgentEvalAssessment row = new AgentEvalAssessment();
        row.setId("as-1");
        row.setVerdict("FAIL");
        Map<String, Object> attributes = new LinkedHashMap<>();
        attributes.put("summary", "机评摘要");
        row.setAttributes(attributes);
        when(mapper.selectById("as-1")).thenReturn(row);

        AgentEvalAssessment reviewed = service.review("as-1", "PASS", " 证据充分 ",
                List.of("误判"), null);

        ArgumentCaptor<AgentEvalAssessment> captor = ArgumentCaptor.forClass(AgentEvalAssessment.class);
        verify(mapper).updateById(captor.capture());
        assertThat(reviewed.getVerdict()).isEqualTo("FAIL");
        assertThat(reviewed.getHumanVerdict()).isEqualTo("PASS");
        assertThat(reviewed.getHumanNote()).isEqualTo("证据充分");
        assertThat(reviewed.getReviewStatus()).isEqualTo("DONE");
        assertThat(reviewed.getReviewedBy()).isEqualTo("local");
        assertThat(reviewed.getReviewedAt()).isNotNull();
        assertThat(reviewed.getAttributes()).containsEntry("summary", "机评摘要")
                .containsEntry("humanTags", List.of("误判"));

        assertThatThrownBy(() -> service.review("as-1", "MAYBE", null, null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("PASS / FAIL / UNSURE");
    }

    /** 最新质量结论：优先非确定性定义，没有时回退确定性。 */
    @Test
    void shouldPickLatestNonDeterministicQualityPerRun() {
        AgentEvalAssessment deterministic1 = assessment("as-d1", EvalDefinitions.QUALITY_DETERMINISTIC,
                "run-1", "PASS", LocalDateTime.now().minusMinutes(2));
        AgentEvalAssessment judge1 = assessment("as-j1", EvalDefinitions.QUALITY_MAIN_CHAT,
                "run-1", "WARN", LocalDateTime.now().minusMinutes(1));
        AgentEvalAssessment deterministic2 = assessment("as-d2", EvalDefinitions.QUALITY_DETERMINISTIC,
                "run-2", "PASS", LocalDateTime.now().minusMinutes(3));
        when(mapper.selectList(any())).thenReturn(List.of(judge1, deterministic1, deterministic2));

        Map<String, AgentEvalAssessment> latest =
                service.latestQualityByRun(List.of("run-1", "run-2"));

        assertThat(latest.get("run-1").getId()).isEqualTo("as-j1");
        assertThat(latest.get("run-2").getId()).isEqualTo("as-d2");
    }

    /** 复核统计：待复核数量/最久等待、已复核数与人工改判率。 */
    @Test
    void shouldComputeReviewStats() {
        AgentEvalAssessment pending = assessment("as-p", EvalDefinitions.QUALITY_MAIN_CHAT,
                "run-1", "FAIL", LocalDateTime.now().minusHours(2));
        pending.setReviewStatus("PENDING");
        AgentEvalAssessment disagree = assessment("as-r1", EvalDefinitions.QUALITY_MAIN_CHAT,
                "run-2", "FAIL", LocalDateTime.now().minusHours(3));
        disagree.setReviewStatus("DONE");
        disagree.setHumanVerdict("PASS");
        AgentEvalAssessment agree = assessment("as-r2", EvalDefinitions.QUALITY_MAIN_CHAT,
                "run-3", "PASS", LocalDateTime.now().minusHours(3));
        agree.setReviewStatus("DONE");
        agree.setHumanVerdict("PASS");
        when(mapper.selectList(any())).thenReturn(List.of(pending), List.of(disagree, agree));

        AgentEvalAssessmentService.ReviewStats stats = service.reviewStats();

        assertThat(stats.pending()).isEqualTo(1);
        assertThat(stats.oldestPendingHours()).isBetween(1.9, 2.1);
        assertThat(stats.reviewed()).isEqualTo(2);
        assertThat(stats.overrideRate()).isEqualTo(0.5);
    }

    /** 本周 LLM token 只统计 evaluator_type=LLM 的记录（SQL 已按 evaluator_type 过滤）。 */
    @Test
    void shouldSumLlmTokensThisWeek() {
        AgentEvalAssessment llm = assessment("as-l", EvalDefinitions.QUALITY_MAIN_CHAT,
                "run-1", "PASS", LocalDateTime.now());
        llm.setEvaluatorType("LLM");
        llm.setTokens(120);
        when(mapper.selectList(any())).thenReturn(List.of(llm));

        assertThat(service.llmTokensThisWeek()).isEqualTo(120);
    }

    /** 构造台账行。 */
    private static AgentEvalAssessment assessment(String id, String definitionId, String runId,
                                                  String verdict, LocalDateTime occurredAt) {
        AgentEvalAssessment row = new AgentEvalAssessment();
        row.setId(id);
        row.setDefinitionId(definitionId);
        row.setFamily("QUALITY");
        row.setRunId(runId);
        row.setSubjectType("RUN");
        row.setSubjectId(runId);
        row.setVerdict(verdict);
        row.setScore(BigDecimal.valueOf(3.5));
        row.setReviewStatus("NONE");
        row.setOccurredAt(occurredAt);
        row.setCreatedAt(occurredAt);
        return row;
    }
}
