package com.mychat.agent.eval;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.config.AgentEvalProperties;
import com.mychat.entity.po.AgentEvalIncident;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentEvalIncidentMapper;
import com.mychat.mapper.AgentRunMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 失败事故台账：建单、指纹合并、幂等、状态机、转回归用例与回填。 */
class AgentEvalIncidentServiceTest {

    @TempDir
    Path tempDir;

    private AgentEvalIncidentMapper incidentMapper;
    private AgentRunMapper runMapper;
    private AgentRunRepository repository;
    private AgentEvalProperties properties;
    private AgentEvalIncidentService service;

    @BeforeEach
    void setUp() {
        incidentMapper = mock(AgentEvalIncidentMapper.class);
        runMapper = mock(AgentRunMapper.class);
        repository = mock(AgentRunRepository.class);
        properties = new AgentEvalProperties();
        properties.setInboxDir(tempDir.toString());
        service = new AgentEvalIncidentService(incidentMapper, runMapper, repository,
                new AgentFailureDiagnosisService(), properties, new ObjectMapper());
    }

    /** 异常终态自动建单：根因、指纹、证据步骤与 OPEN 状态。 */
    @Test
    void shouldCreateIncidentForFailedRun() {
        AgentRun run = roleplayFailed("run-1");
        when(repository.require("run-1")).thenReturn(run);
        when(repository.listSteps("run-1")).thenReturn(finishRejectSteps("run-1"));
        when(repository.listApprovals("run-1")).thenReturn(List.of());
        when(incidentMapper.selectList(any())).thenReturn(List.of(), List.of());

        AgentEvalIncident created = service.onRunTerminal("run-1");

        ArgumentCaptor<AgentEvalIncident> captor = ArgumentCaptor.forClass(AgentEvalIncident.class);
        verify(incidentMapper).insert(captor.capture());
        AgentEvalIncident row = captor.getValue();
        assertThat(created).isSameAs(row);
        assertThat(row.getId()).startsWith("inc-");
        assertThat(row.getRunId()).isEqualTo("run-1");
        assertThat(row.getLastRunId()).isEqualTo("run-1");
        assertThat(row.getScenario()).isEqualTo("ROLEPLAY");
        assertThat(row.getFailureCode()).isEqualTo("DECISION_ERROR");
        assertThat(row.getRootCauseCode()).isEqualTo("ROLEPLAY_FINISH_REJECTED");
        assertThat(row.getStatus()).isEqualTo("OPEN");
        assertThat(row.getOccurrenceCount()).isEqualTo(1);
        assertThat(row.getEvidenceStepId()).isEqualTo("run-1-finish-reject-4");
        assertThat(row.getFingerprint())
                .startsWith("ROLEPLAY|DECISION_ERROR|ROLEPLAY_FINISH_REJECTED|");
    }

    /** 控制类终态不建单。 */
    @Test
    void shouldSkipControlRuns() {
        AgentRun run = baseRun("run-c", "ROLEPLAY", "CANCELLED", "CANCELLED", "用户取消");
        when(repository.require("run-c")).thenReturn(run);
        when(repository.listSteps("run-c")).thenReturn(List.of());
        when(repository.listApprovals("run-c")).thenReturn(List.of());
        when(incidentMapper.selectList(any())).thenReturn(List.of());

        assertThat(service.onRunTerminal("run-c")).isNull();
        verify(incidentMapper, never()).insert(any(AgentEvalIncident.class));
    }

    /** 幂等：同一 Run 已有事故时直接返回旧单，不重复插入。 */
    @Test
    void shouldBeIdempotentByRunId() {
        AgentEvalIncident existing = incident("inc-old", "run-1", "OPEN");
        when(repository.require("run-1")).thenReturn(roleplayFailed("run-1"));
        when(incidentMapper.selectList(any())).thenReturn(List.of(existing));

        assertThat(service.onRunTerminal("run-1")).isSameAs(existing);
        verify(incidentMapper, never()).insert(any(AgentEvalIncident.class));
        verify(incidentMapper, never()).updateById(any(AgentEvalIncident.class));
    }

    /** 同指纹未关闭事故合并：累计次数并更新最近 Run/时间。 */
    @Test
    void shouldMergeIntoOpenIncidentWithSameFingerprint() {
        AgentEvalIncident open = incident("inc-open", "run-old", "OPEN");
        open.setOccurrenceCount(2);
        when(repository.require("run-2")).thenReturn(roleplayFailed("run-2"));
        when(repository.listSteps("run-2")).thenReturn(finishRejectSteps("run-2"));
        when(repository.listApprovals("run-2")).thenReturn(List.of());
        when(incidentMapper.selectList(any())).thenReturn(List.of(), List.of(open));

        AgentEvalIncident result = service.onRunTerminal("run-2");

        assertThat(result).isSameAs(open);
        assertThat(open.getOccurrenceCount()).isEqualTo(3);
        assertThat(open.getLastRunId()).isEqualTo("run-2");
        verify(incidentMapper, never()).insert(any(AgentEvalIncident.class));
        verify(incidentMapper).updateById(open);
    }

    /** 状态机：非法跳转拒绝，合法跳转写验证人/关闭时间。 */
    @Test
    void shouldValidateIncidentTransitions() {
        AgentEvalIncident row = incident("inc-1", "run-1", "OPEN");
        when(incidentMapper.selectById("inc-1")).thenReturn(row);
        assertThatThrownBy(() -> service.transition("inc-1", "CLOSED", null, null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("非法状态流转");
        assertThatThrownBy(() -> service.transition("inc-1", "BOGUS", null, null))
                .isInstanceOf(IllegalArgumentException.class);

        AgentEvalIncident triaged = service.transition("inc-1", "TRIAGED", "已确认", "local");
        assertThat(triaged.getStatus()).isEqualTo("TRIAGED");
        assertThat(triaged.getFixNote()).isEqualTo("已确认");

        row.setStatus("FIXED");
        AgentEvalIncident verified = service.transition("inc-1", "VERIFIED", "回归通过", "local");
        assertThat(verified.getStatus()).isEqualTo("VERIFIED");
        assertThat(verified.getVerifiedBy()).isEqualTo("local");
        assertThat(verified.getVerifiedAt()).isNotNull();
        AgentEvalIncident closed = service.transition("inc-1", "CLOSED", null, null);
        assertThat(closed.getClosedAt()).isNotNull();
        AgentEvalIncident reopened = service.transition("inc-1", "OPEN", null, null);
        assertThat(reopened.getStatus()).isEqualTo("OPEN");
        assertThat(reopened.getClosedAt()).isNull();
    }

    /** 转回归用例：写 inbox 文件、推进 REPRODUCED，生成用例可被 EvalHarness 复现。 */
    @Test
    void shouldExportRunnableCaseAndReproduceFinishRejected() throws Exception {
        AgentEvalIncident row = incident("inc-1", "run-1", "OPEN");
        row.setRootCauseCode("ROLEPLAY_FINISH_REJECTED");
        row.setFailureCode("DECISION_ERROR");
        row.setScenario("ROLEPLAY");
        AgentRun run = roleplayFailed("run-1");
        when(incidentMapper.selectById("inc-1")).thenReturn(row);
        when(repository.require("run-1")).thenReturn(run);
        when(repository.listSteps("run-1")).thenReturn(finishRejectSteps("run-1"));
        when(repository.listApprovals("run-1")).thenReturn(List.of());

        Map<String, Object> result = service.toCase("inc-1");

        Path file = tempDir.resolve("incident-inc-1.json");
        assertThat(Files.exists(file)).isTrue();
        assertThat(result).containsEntry("runnable", true)
                .containsEntry("caseId", "incident-inc-1");
        assertThat(row.getStatus()).isEqualTo("REPRODUCED");
        assertThat(row.getCaseRef()).endsWith("incident-inc-1.json");
        EvalCase exported = new ObjectMapper().readValue(file.toFile(), EvalCase.class);
        assertThat(exported.answerPolicy()).isEqualTo("roleplay");
        assertThat(exported.actions()).containsExactly("roleplay");
        assertThat(exported.stubTurns()).hasSize(4);
        assertThat(exported.expect().failureCode()).isEqualTo("DECISION_ERROR");
        assertThat(exported.expect().guardRule()).isEqualTo("FINISH_REJECTED");

        EvalResult reproduced = new EvalHarness().run(exported);

        assertThat(reproduced.result().status().name()).isEqualTo("FAILED");
        assertThat(String.valueOf(reproduced.result().metrics().get("failureCode")))
                .isEqualTo("DECISION_ERROR");
        assertThat(reproduced.guardRules()).contains("FINISH_REJECTED");
    }

    /** 转回归用例（解析失败类）：raw 原文直接进桩模型并可复现。 */
    @Test
    void shouldExportRunnableDecisionParseCase() throws Exception {
        AgentEvalIncident row = incident("inc-2", "run-2", "TRIAGED");
        row.setRootCauseCode("DECISION_PARSE");
        row.setFailureCode("DECISION_ERROR");
        row.setScenario("MAIN_CHAT");
        AgentRun run = baseRun("run-2", "MAIN_CHAT", "FAILED", "DECISION_ERROR",
                "决策失败: 决策输出两次校验失败: 解析失败");
        when(incidentMapper.selectById("inc-2")).thenReturn(row);
        when(repository.require("run-2")).thenReturn(run);
        when(repository.listSteps("run-2")).thenReturn(List.of());
        when(repository.listApprovals("run-2")).thenReturn(List.of());

        service.toCase("inc-2");

        EvalCase exported = new ObjectMapper()
                .readValue(tempDir.resolve("incident-inc-2.json").toFile(), EvalCase.class);
        assertThat(exported.runnable()).isTrue();
        assertThat(exported.answerPolicy()).isEqualTo("direct");
        assertThat(exported.stubTurns().get(0).raw()).isEqualTo("not-json-output");
        assertThat(exported.expect().failureCode()).isEqualTo("DECISION_ERROR");

        EvalResult reproduced = new EvalHarness().run(exported);

        assertThat(reproduced.result().status().name()).isEqualTo("FAILED");
        assertThat(String.valueOf(reproduced.result().metrics().get("failureCode")))
                .isEqualTo("DECISION_ERROR");
    }

    /** 暂不能机制复现的根因导出 runnable=false 的占位用例。 */
    @Test
    void shouldMarkNonRunnableCase() throws Exception {
        AgentEvalIncident row = incident("inc-3", "run-3", "OPEN");
        row.setRootCauseCode("BUDGET_STEP");
        row.setFailureCode("STEP_BUDGET");
        row.setScenario("MAIN_CHAT");
        when(incidentMapper.selectById("inc-3")).thenReturn(row);
        when(repository.require("run-3")).thenReturn(baseRun("run-3", "MAIN_CHAT",
                "BUDGET_EXHAUSTED", "STEP_BUDGET", "超过最大步骤预算"));
        when(repository.listSteps("run-3")).thenReturn(List.of());
        when(repository.listApprovals("run-3")).thenReturn(List.of());

        Map<String, Object> result = service.toCase("inc-3");

        assertThat(result).containsEntry("runnable", false);
        EvalCase exported = new ObjectMapper()
                .readValue(tempDir.resolve("incident-inc-3.json").toFile(), EvalCase.class);
        assertThat(exported.runnable()).isFalse();
    }

    /** 历史回填：未建单的异常 Run 补单；已有事故跳过。 */
    @Test
    void shouldBackfillIdempotently() {
        AgentRun failed = roleplayFailed("run-1");
        when(runMapper.selectList(any())).thenReturn(List.of(failed));
        when(repository.require("run-1")).thenReturn(failed);
        when(repository.listSteps("run-1")).thenReturn(finishRejectSteps("run-1"));
        when(repository.listApprovals("run-1")).thenReturn(List.of());
        when(incidentMapper.selectList(any())).thenReturn(List.of(), List.of());

        int processed = service.backfill(7);

        assertThat(processed).isEqualTo(1);
        verify(incidentMapper).insert(any(AgentEvalIncident.class));

        AgentEvalIncidentMapper secondMapper = mock(AgentEvalIncidentMapper.class);
        when(secondMapper.selectList(any())).thenReturn(List.of(incident("inc-old", "run-1", "OPEN")));
        AgentEvalIncidentService second = new AgentEvalIncidentService(secondMapper, runMapper,
                repository, new AgentFailureDiagnosisService(), properties, new ObjectMapper());
        assertThat(second.backfill(7)).isZero();
        verify(secondMapper, never()).insert(any(AgentEvalIncident.class));
    }

    /** 质量 FAIL 生成 QUALITY_LOW 事故；同指纹合并。 */
    @Test
    void shouldCreateQualityIncidentAndMerge() {
        AgentRun run = baseRun("run-q", "PAPER_WAREHOUSE_ANALYST", "SUCCEEDED", null, null);
        when(incidentMapper.selectList(any())).thenReturn(List.of());
        AgentEvalIncident created = service.onQualityFailed(run,
                EvalDefinitions.QUALITY_WAREHOUSE, "FAIL", "证据不足");
        assertThat(created.getRootCauseCode()).isEqualTo("QUALITY_LOW");
        assertThat(created.getFailureCode()).isEqualTo("QUALITY");
        assertThat(created.getRunId()).isEqualTo("run-q");
        assertThat(created.getRootCauseDetail()).contains("证据不足");

        AgentEvalIncident open = incident("inc-q", "run-q", "OPEN");
        open.setOccurrenceCount(1);
        when(incidentMapper.selectList(any())).thenReturn(List.of(open));
        AgentEvalIncident merged = service.onQualityFailed(run,
                EvalDefinitions.QUALITY_WAREHOUSE, "FAIL", "证据不足");
        assertThat(merged).isSameAs(open);
        assertThat(open.getOccurrenceCount()).isEqualTo(2);
    }

    /** 构造角色扮演失败 Run。 */
    private static AgentRun roleplayFailed(String runId) {
        return baseRun(runId, "ROLEPLAY", "FAILED", "DECISION_ERROR",
                "角色扮演回合未调用 roleplay 动作，无法生成回复");
    }

    /** 构造基础 Run。 */
    private static AgentRun baseRun(String id, String scenario, String status,
                                    String failureCode, String error) {
        AgentRun run = new AgentRun();
        run.setId(id);
        run.setScenario(scenario);
        run.setStatus(status);
        run.setFailureCode(failureCode);
        run.setErrorMessage(error);
        run.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        run.setStartedAt(run.getCreatedAt());
        run.setCompletedAt(LocalDateTime.now());
        return run;
    }

    /** 构造 4 条 finish 拒绝 GUARDRAIL Span。 */
    private static List<AgentRunStep> finishRejectSteps(String runId) {
        List<AgentRunStep> steps = new java.util.ArrayList<>();
        for (int i = 1; i <= 4; i++) {
            AgentRunStep step = new AgentRunStep();
            step.setId(runId + "-finish-reject-" + i);
            step.setRunId(runId);
            step.setStepType("GUARDRAIL");
            step.setStatus("SUCCEEDED");
            step.setDisplayName("FINISH_REJECTED");
            step.setMetadata(Map.of("rule", "FINISH_REJECTED", "rejections", i,
                    "failureCode", i == 4 ? "DECISION_ERROR" : ""));
            step.setCreatedAt(LocalDateTime.now().minusSeconds(5));
            steps.add(step);
        }
        return steps;
    }

    /** 构造事故行。 */
    private static AgentEvalIncident incident(String id, String runId, String status) {
        AgentEvalIncident row = new AgentEvalIncident();
        row.setId(id);
        row.setRunId(runId);
        row.setLastRunId(runId);
        row.setScenario("ROLEPLAY");
        row.setFailureCode("DECISION_ERROR");
        row.setRootCauseCode("ROLEPLAY_FINISH_REJECTED");
        row.setRootCauseDetail("摘要");
        row.setFingerprint("fp-" + id);
        row.setOccurrenceCount(1);
        row.setSeverity("MEDIUM");
        row.setStatus(status);
        row.setFirstSeenAt(LocalDateTime.now().minusHours(1));
        row.setLastSeenAt(LocalDateTime.now());
        row.setCreatedAt(LocalDateTime.now().minusHours(1));
        row.setUpdatedAt(LocalDateTime.now());
        return row;
    }
}
