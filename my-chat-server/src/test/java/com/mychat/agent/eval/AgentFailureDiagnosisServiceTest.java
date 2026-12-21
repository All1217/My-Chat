package com.mychat.agent.eval;

import com.mychat.entity.po.AgentApproval;
import com.mychat.entity.po.AgentRun;
import com.mychat.entity.po.AgentRunStep;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 失败根因诊断：判定优先级、MODEL 尝试解析、控制类排除与历史兜底。 */
class AgentFailureDiagnosisServiceTest {

    private final AgentFailureDiagnosisService service = new AgentFailureDiagnosisService();

    /** 角色扮演 finish 被拒：由 GUARDRAIL Span 归因，带原始输出预览与出错尝试。 */
    @Test
    void shouldDiagnoseRoleplayFinishRejectedWithAttemptPreview() {
        AgentRun run = run("FAILED", "DECISION_ERROR", "角色扮演回合未调用 roleplay 动作，无法生成回复");
        List<AgentRunStep> steps = new ArrayList<>();
        steps.add(modelStep("run-1-model-1-1", 1, 1, "PLANNER_PARSE", "not-json"));
        for (int i = 1; i <= 4; i++) {
            steps.add(guardStep("run-1-finish-reject-" + i, "FINISH_REJECTED",
                    Map.of("rule", "FINISH_REJECTED", "rejections", i,
                            "failureCode", i == 4 ? "DECISION_ERROR" : "")));
        }

        RunDiagnosis diagnosis = service.diagnose(run, steps, List.of());

        assertThat(diagnosis.rootCauseCode()).isEqualTo("ROLEPLAY_FINISH_REJECTED");
        assertThat(diagnosis.failureCode()).isEqualTo("DECISION_ERROR");
        assertThat(diagnosis.control()).isFalse();
        assertThat(service.incidentWorthy(diagnosis)).isTrue();
        assertThat(diagnosis.rootCauseTitle())
                .isEqualTo(FailurePlaybook.get("ROLEPLAY_FINISH_REJECTED").title());
        assertThat(diagnosis.attempts()).hasSize(1);
        assertThat(diagnosis.attempts().get(0).rawOutputPreview()).contains("not-json");
        assertThat(diagnosis.attempts().get(0).failureKind()).isEqualTo("PLANNER_PARSE");
        assertThat(diagnosis.originStepId()).isEqualTo("run-1-finish-reject-4");
        assertThat(diagnosis.reproduce()).isNotEmpty();
        assertThat(diagnosis.playbookVersion()).isEqualTo(FailurePlaybook.VERSION);
    }

    /** 两次解析失败：定位到最后一次 MODEL 尝试并归因 DECISION_PARSE。 */
    @Test
    void shouldDiagnoseDecisionParseAndLocateOriginAttempt() {
        AgentRun run = run("FAILED", "DECISION_ERROR", "决策失败: 决策输出两次校验失败: 解析失败");
        List<AgentRunStep> steps = List.of(
                modelStep("run-1-model-2-1", 2, 1, "PLANNER_VALIDATION", "bad-1"),
                modelStep("run-1-model-2-2", 2, 2, "PLANNER_VALIDATION", "bad-2"));

        RunDiagnosis diagnosis = service.diagnose(run, steps, List.of());

        assertThat(diagnosis.rootCauseCode()).isEqualTo("DECISION_PARSE");
        assertThat(diagnosis.attempts()).hasSize(2);
        assertThat(diagnosis.attempts().get(1).attempt()).isEqualTo(2);
        assertThat(diagnosis.originAttempt()).isEqualTo(2);
        assertThat(diagnosis.originStepIndex()).isEqualTo(2);
        assertThat(diagnosis.evidence()).isNotEmpty();
    }

    /** 模型传输/超时失败与空结果分别归因。 */
    @Test
    void shouldDiagnoseTransportAndEmptyDecision() {
        RunDiagnosis transport = service.diagnose(
                run("FAILED", "DECISION_ERROR", "决策失败: timeout"), List.of(), List.of());
        RunDiagnosis empty = service.diagnose(
                run("FAILED", "DECISION_ERROR", "决策器返回空结果"), List.of(), List.of());

        assertThat(transport.rootCauseCode()).isEqualTo("MODEL_TRANSPORT");
        assertThat(empty.rootCauseCode()).isEqualTo("DECISION_EMPTY");
    }

    /** 控制类（取消/信号暂停/等待审批）不算事故。 */
    @Test
    void shouldExcludeControlCasesFromIncidents() {
        RunDiagnosis cancelled = service.diagnose(
                run("CANCELLED", "CANCELLED", "用户取消"), List.of(), List.of());
        AgentRun paused = run("PAUSED", null, "用户手动暂停");
        RunDiagnosis pausedBySignal = service.diagnose(paused, List.of(), List.of());
        RunDiagnosis waiting = service.diagnose(
                run("WAITING_APPROVAL", "APPROVAL_WAIT", "等待批准"), List.of(), List.of());

        assertThat(cancelled.rootCauseCode()).isEqualTo("CONTROL_CANCELLED");
        assertThat(cancelled.control()).isTrue();
        assertThat(pausedBySignal.rootCauseCode()).isEqualTo("CONTROL_PAUSED");
        assertThat(pausedBySignal.control()).isTrue();
        assertThat(waiting.rootCauseCode()).isEqualTo("APPROVAL_PENDING");
        assertThat(waiting.control()).isTrue();
        assertThat(service.incidentWorthy(cancelled)).isFalse();
        assertThat(service.incidentWorthy(pausedBySignal)).isFalse();
        assertThat(service.incidentWorthy(waiting)).isFalse();
    }

    /** 守卫命中与预算耗尽（含历史无 failure_code 的文案兜底）。 */
    @Test
    void shouldDiagnoseGuardAndBudgetWithHistoricalFallback() {
        RunDiagnosis guard = service.diagnose(
                run("PAUSED", "GUARD_PAUSED", "重复动作"), List.of(), List.of());
        RunDiagnosis budget = service.diagnose(
                run("BUDGET_EXHAUSTED", "STEP_BUDGET", "超过最大步骤预算"), List.of(), List.of());
        RunDiagnosis historicalBudget = service.diagnose(
                run("BUDGET_EXHAUSTED", null, "超过最大步骤预算"), List.of(), List.of());
        RunDiagnosis historicalGuard = service.diagnose(
                run("PAUSED", null, "命中重复动作守卫"), List.of(), List.of());

        assertThat(guard.rootCauseCode()).isEqualTo("GUARD_REPEAT_ACTION");
        assertThat(budget.rootCauseCode()).isEqualTo("BUDGET_STEP");
        assertThat(historicalBudget.rootCauseCode()).isEqualTo("BUDGET_STEP");
        assertThat(historicalGuard.rootCauseCode()).isEqualTo("GUARD_REPEAT_ACTION");
    }

    /** 成功 Run 不生成诊断。 */
    @Test
    void shouldReturnNullForSucceededRun() {
        assertThat(service.diagnose(run("SUCCEEDED", null, null), List.of(), List.of())).isNull();
        assertThat(service.diagnose(null, List.of(), List.of())).isNull();
    }

    /** 构造 Run。 */
    private static AgentRun run(String status, String failureCode, String error) {
        AgentRun run = new AgentRun();
        run.setId("run-1");
        run.setScenario("ROLEPLAY");
        run.setStatus(status);
        run.setFailureCode(failureCode);
        run.setErrorMessage(error);
        run.setCreatedAt(LocalDateTime.now().minusMinutes(1));
        run.setStartedAt(run.getCreatedAt());
        run.setCompletedAt(LocalDateTime.now());
        return run;
    }

    /** 构造 MODEL Span。 */
    private static AgentRunStep modelStep(String id, int stepIndex, int attempt,
                                          String failureKind, String rawPreview) {
        AgentRunStep step = new AgentRunStep();
        step.setId(id);
        step.setRunId("run-1");
        step.setStepType("MODEL");
        step.setStatus("FAILED");
        step.setDisplayName("planner");
        step.setMetadata(Map.of("attemptStep", stepIndex, "failureKind", failureKind,
                "rawOutputPreview", rawPreview));
        step.setCreatedAt(LocalDateTime.now().minusSeconds(30 - attempt));
        return step;
    }

    /** 构造 GUARDRAIL Span。 */
    private static AgentRunStep guardStep(String id, String rule, Map<String, Object> metadata) {
        AgentRunStep step = new AgentRunStep();
        step.setId(id);
        step.setRunId("run-1");
        step.setStepType("GUARDRAIL");
        step.setStatus("SUCCEEDED");
        step.setDisplayName(rule);
        step.setMetadata(metadata);
        step.setCreatedAt(LocalDateTime.now().minusSeconds(10));
        return step;
    }
}
