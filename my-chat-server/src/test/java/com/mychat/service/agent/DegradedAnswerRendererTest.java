package com.mychat.service.agent;

import com.mychat.agent.api.AgentFailureCode;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 降级答复渲染器：只对可降级失败产出短文案。 */
class DegradedAnswerRendererTest {

    private final DegradedAnswerRenderer renderer = new DegradedAnswerRenderer();

    /** 6 个可降级失败都应有非空、可读、带 runId 的答复。 */
    @Test
    void shouldRenderDegradableFailures() {
        for (AgentFailureCode code : AgentFailureCode.values()) {
            if (!code.degradable()) {
                continue;
            }
            AgentRunResult result = result(code, AgentRunResult.Status.PAUSED,
                    "观察内容", Map.of("failureCode", code.name(), "runId", "run-1"));

            String answer = renderer.render(result);

            assertThat(answer).as("code=%s", code)
                    .startsWith("[未完成]")
                    .contains(code.userMessage())
                    .contains("run-1")
                    .contains("已完成 1 步");
            assertThat(answer.lines().count()).isLessThanOrEqualTo(3);
        }
    }

    /** 不可降级的失败保持原来的错误路径。 */
    @Test
    void shouldNotRenderNonDegradableFailures() {
        for (AgentFailureCode code : AgentFailureCode.values()) {
            if (code.degradable() || code == AgentFailureCode.DECISION_FINISH) {
                continue;
            }
            AgentRunResult result = result(code, AgentRunResult.Status.FAILED,
                    "", Map.of("failureCode", code.name(), "runId", "run-1"));
            assertThat(renderer.render(result)).as("code=%s", code).isBlank();
        }
    }

    /** 成功结果不降级。 */
    @Test
    void shouldNotRenderSuccessfulResult() {
        AgentRunResult result = new AgentRunResult(
                AgentRunResult.Status.SUCCEEDED, "ok", List.of(), null,
                Map.of("failureCode", "DECISION_FINISH"));
        assertThat(renderer.render(result)).isBlank();
    }

    /** 长观察压平并截断，不把完整工具结果带进用户答复。 */
    @Test
    void shouldTruncateAndFlattenObservation() {
        String longObservation = "a".repeat(1_500) + "\nsecond line";
        AgentRunResult result = result(AgentFailureCode.STEP_BUDGET,
                AgentRunResult.Status.BUDGET_EXHAUSTED, longObservation,
                Map.of("failureCode", "STEP_BUDGET", "runId", "run-2"));

        String answer = renderer.render(result);

        assertThat(answer).contains("…").doesNotContain("\nsecond line");
        assertThat(answer.length()).isLessThan(1_500);
    }

    /** 降级时带出信息量最大的观察，而不是最后一步的空壳回读头。 */
    @Test
    void shouldPreferSubstantiveObservationOnDegrade() {
        AgentStepResult search = new AgentStepResult(
                1, "search", AgentStepResult.Status.SUCCEEDED,
                "1. 结论要点\n- A 项目\n- B 项目", null, Map.of());
        AgentStepResult recall = new AgentStepResult(
                2, "recall", AgentStepResult.Status.SUCCEEDED,
                "【回读 art:s1｜字符 4100-4101 / 共 4101｜本次已返回末段】 ]", null, Map.of());
        AgentRunResult result = new AgentRunResult(
                AgentRunResult.Status.BUDGET_EXHAUSTED, "", List.of(search, recall), "预算耗尽",
                Map.of("failureCode", "STEP_BUDGET", "runId", "run-9"));

        String answer = renderer.render(result);

        assertThat(answer).contains("结论要点").contains("已完成 2 步").contains("run-9");
        assertThat(answer).doesNotContain("4100-4101");
    }

    /** 构造带一条步骤的结果。 */
    private AgentRunResult result(AgentFailureCode code, AgentRunResult.Status status,
                                  String observation, Map<String, Object> metrics) {
        AgentStepResult step = new AgentStepResult(
                1, "read", AgentStepResult.Status.SUCCEEDED, observation, null, Map.of());
        return new AgentRunResult(status, "", List.of(step), code.userMessage(), metrics);
    }
}
