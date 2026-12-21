package com.mychat.agent.monitor;

import com.mychat.agent.eval.AgentEvalOverviewService;
import com.mychat.agent.eval.AgentFailureDiagnosisService;
import com.mychat.agent.eval.FailurePlaybook;
import com.mychat.entity.po.AgentApproval;
import com.mychat.entity.po.AgentEvalAssessment;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import com.mychat.mapper.AgentApprovalMapper;
import com.mychat.mapper.AgentRunMapper;
import com.mychat.mapper.AgentRunStepMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 通用 Agent 监测聚合口径。 */
@ExtendWith(MockitoExtension.class)
class AgentMonitorServiceTest {

    @Mock
    private AgentRunMapper runMapper;
    @Mock
    private AgentRunStepMapper stepMapper;
    @Mock
    private AgentApprovalMapper approvalMapper;

    /** 汇总状态、分母、场景与失败原因。 */
    @Test
    void shouldAggregateRunSummary() {
        LocalDateTime now = LocalDateTime.now();
        AgentRun succeeded = run("run-1", "PAPER_TRADER", "SUCCEEDED",
                now.minusHours(2), now.minusHours(2).plusSeconds(10), 1000L, null);
        AgentRun failed = run("run-2", "PAPER_TRADER", "FAILED",
                now.minusHours(1), now.minusHours(1).plusSeconds(5), 200L, "模型超时");
        AgentRun paused = run("run-3", "PAPER_RESEARCH", "PAUSED",
                now.minusMinutes(5), null, 0L, null);
        when(runMapper.selectList(any())).thenReturn(List.of(succeeded, failed, paused));
        when(stepMapper.selectList(any())).thenReturn(List.of(
                step("run-1", "STEP", "paper_trade_review"),
                step("run-1", "TOOL", "recordAiDecisions"),
                step("run-2", "STEP", "paper_trade_review")));
        when(approvalMapper.selectList(any())).thenReturn(List.of(
                approval("run-3", "PENDING")));
        AgentMonitorService service = new AgentMonitorService(
                runMapper, stepMapper, approvalMapper);

        AgentMonitorSummaryVO summary = service.summary(7, null);

        assertThat(summary.totals().runs()).isEqualTo(3);
        assertThat(summary.totals().succeeded()).isEqualTo(1);
        assertThat(summary.totals().failed()).isEqualTo(1);
        assertThat(summary.totals().paused()).isEqualTo(1);
        assertThat(summary.totals().pendingApprovals()).isEqualTo(1);
        assertThat(summary.metrics().successRate()).isEqualTo(0.5);
        assertThat(summary.metrics().avgDurationMs()).isEqualTo(7500L);
        assertThat(summary.metrics().totalTokens()).isEqualTo(1200L);
        assertThat(summary.metrics().steps()).isEqualTo(3);
        assertThat(summary.metrics().spanCount()).isEqualTo(3);
        assertThat(summary.metrics().tools()).isEqualTo(1);
        assertThat(summary.trend()).hasSize(7);
        assertThat(summary.trend().stream()
                .mapToLong(point -> point.succeeded() + point.failed() + point.paused()
                        + point.other()).sum()).isEqualTo(summary.totals().runs());
        assertThat(summary.scenarios()).extracting(AgentMonitorSummaryVO.ScenarioStat::scenario)
                .containsExactlyInAnyOrder("PAPER_TRADER", "PAPER_RESEARCH");
        assertThat(summary.failures()).extracting(AgentMonitorSummaryVO.FailureStat::code)
                .contains("MODEL_TRANSPORT");
        assertThat(summary.failures()).extracting(AgentMonitorSummaryVO.FailureStat::reason)
                .contains(FailurePlaybook.get("MODEL_TRANSPORT").title());
    }

    /** 失败根因覆盖 PAUSED(GUARD)/BUDGET_EXHAUSTED/FAILED；控制类不进入失败 Top。 */
    @Test
    void shouldAggregateFailureCodesBeyondFailedStatus() {
        LocalDateTime now = LocalDateTime.now();
        AgentRun guard = run("run-1", "MAIN_CHAT", "PAUSED",
                now.minusMinutes(3), null, 0L, "重复动作");
        guard.setFailureCode("GUARD_PAUSED");
        AgentRun budget = run("run-2", "MAIN_CHAT", "BUDGET_EXHAUSTED",
                now.minusMinutes(2), now.minusMinutes(1), 10L, "超过最大步骤预算");
        budget.setFailureCode("STEP_BUDGET");
        AgentRun legacy = run("run-3", "MAIN_CHAT", "FAILED",
                now.minusMinutes(1), now, 5L, "模型超时");
        when(runMapper.selectList(any())).thenReturn(List.of(guard, budget, legacy));
        when(stepMapper.selectList(any())).thenReturn(List.of());
        when(approvalMapper.selectList(any())).thenReturn(List.of());
        AgentMonitorService service = new AgentMonitorService(
                runMapper, stepMapper, approvalMapper);

        AgentMonitorSummaryVO summary = service.summary(7, null);

        assertThat(summary.failures()).extracting(AgentMonitorSummaryVO.FailureStat::code)
                .contains("GUARD_REPEAT_ACTION", "BUDGET_STEP", "MODEL_TRANSPORT");
        assertThat(summary.failures()).extracting(AgentMonitorSummaryVO.FailureStat::reason)
                .contains(FailurePlaybook.get("GUARD_REPEAT_ACTION").title(),
                        FailurePlaybook.get("BUDGET_STEP").title(),
                        FailurePlaybook.get("MODEL_TRANSPORT").title());
        assertThat(summary.totals().guardPaused()).isEqualTo(1);
        assertThat(summary.totals().budgetExhausted()).isEqualTo(1);
        assertThat(summary.totals().unresolved()).isZero();
    }

    /** 质量/根因过滤与事故关联（新口径列）。 */
    @Test
    void shouldFilterRunsByRootCauseAndQualityAndAttachIncident() {
        LocalDateTime now = LocalDateTime.now();
        AgentRun failed = run("run-1", "ROLEPLAY", "FAILED",
                now.minusMinutes(2), now.minusMinutes(1), 100L, "决策失败");
        failed.setFailureCode("DECISION_ERROR");
        AgentRun ok = run("run-2", "ROLEPLAY", "SUCCEEDED",
                now.minusMinutes(1), now, 50L, null);
        failed.setElapsedMs(1000L);
        ok.setElapsedMs(500L);
        AgentEvalOverviewService overview = mock(AgentEvalOverviewService.class);
        AgentEvalAssessment assessment = new AgentEvalAssessment();
        assessment.setRunId("run-2");
        assessment.setVerdict("PASS");
        assessment.setReviewStatus("NONE");
        assessment.setDefinitionId("run.quality.deterministic@1");
        when(overview.latestQualityByRun(any())).thenReturn(Map.of("run-2", assessment));
        when(runMapper.selectList(any())).thenReturn(List.of(failed, ok));
        when(stepMapper.selectList(any())).thenReturn(List.of(
                step("run-1", "MODEL", null)));
        when(approvalMapper.selectList(any())).thenReturn(List.of());
        AgentMonitorService service = new AgentMonitorService(runMapper, stepMapper,
                approvalMapper, new AgentFailureDiagnosisService(), overview, null);

        List<AgentMonitorRunVO> failedOnly = service.runs(7, null, null,
                "DECISION_PARSE", null, null, 20);
        List<AgentMonitorRunVO> evaluated = service.runs(7, null, null,
                null, "EVALUATED", null, 20);

        assertThat(failedOnly).hasSize(1);
        assertThat(failedOnly.get(0).id()).isEqualTo("run-1");
        assertThat(failedOnly.get(0).rootCauseCode()).isEqualTo("DECISION_PARSE");
        assertThat(failedOnly.get(0).durationMs()).isEqualTo(1000L);
        assertThat(evaluated).hasSize(1);
        assertThat(evaluated.get(0).qualityVerdict()).isEqualTo("PASS");
        assertThat(evaluated.get(0).modelCalls()).isEqualTo(0);
        assertThat(evaluated.get(0).stepCount()).isEqualTo(0);
    }

    /** 无数据时返回零计数和 null 率。 */
    @Test
    void shouldReturnEmptySummaryWithoutSamples() {
        when(runMapper.selectList(any())).thenReturn(List.of());
        AgentMonitorService service = new AgentMonitorService(
                runMapper, stepMapper, approvalMapper);

        AgentMonitorSummaryVO summary = service.summary(7, "PAPER_TRADER");

        assertThat(summary.totals().runs()).isZero();
        assertThat(summary.metrics().successRate()).isNull();
        assertThat(summary.metrics().avgDurationMs()).isNull();
        assertThat(summary.trend()).hasSize(7);
        assertThat(summary.scenarios()).isEmpty();
    }

    /** 明细行携带每轮步骤、工具与待审批数。 */
    @Test
    void shouldAttachStepAndApprovalCountsToRuns() {
        LocalDateTime now = LocalDateTime.now();
        AgentRun run = run("run-1", "PAPER_TRADER", "PAUSED",
                now.minusMinutes(1), null, 0L, null);
        when(runMapper.selectList(any())).thenReturn(List.of(run));
        when(stepMapper.selectList(any())).thenReturn(List.of(
                step("run-1", "STEP", "paper_trade_review"),
                step("run-1", "TOOL", "recordAiDecisions")));
        when(approvalMapper.selectList(any())).thenReturn(List.of(
                approval("run-1", "PENDING")));
        AgentMonitorService service = new AgentMonitorService(
                runMapper, stepMapper, approvalMapper);

        List<AgentMonitorRunVO> runs = service.runs(7, "PAPER_TRADER", null, 20);

        assertThat(runs).hasSize(1);
        assertThat(runs.get(0).stepCount()).isEqualTo(2);
        assertThat(runs.get(0).toolCount()).isEqualTo(1);
        assertThat(runs.get(0).pendingApprovals()).isEqualTo(1);
    }

    private static AgentRun run(String id, String scenario, String status,
                                LocalDateTime created, LocalDateTime completed,
                                long tokens, String error) {
        AgentRun run = new AgentRun();
        run.setId(id);
        run.setScenario(scenario);
        run.setStatus(status);
        run.setCreatedAt(created);
        run.setStartedAt(created);
        run.setCompletedAt(completed);
        run.setUpdatedAt(completed == null ? created : completed);
        run.setTotalTokens(tokens);
        run.setErrorMessage(error);
        return run;
    }

    private static AgentRunStep step(String runId, String type, String action) {
        AgentRunStep step = new AgentRunStep();
        step.setRunId(runId);
        step.setStepType(type);
        step.setActionId(action);
        return step;
    }

    private static AgentApproval approval(String runId, String status) {
        AgentApproval approval = new AgentApproval();
        approval.setRunId(runId);
        approval.setStatus(status);
        return approval;
    }
}
