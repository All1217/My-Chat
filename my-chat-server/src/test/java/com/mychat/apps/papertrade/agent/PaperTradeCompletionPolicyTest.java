package com.mychat.apps.papertrade.agent;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.CompletionRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 交易员完成契约：要求成功决策动作 + 输出契约通过。 */
class PaperTradeCompletionPolicyTest {

    private final PaperTradeCompletionPolicy policy = new PaperTradeCompletionPolicy();

    /** 没有成功 review 动作时拒绝。 */
    @Test
    void shouldRejectWithoutReviewStep() {
        assertThat(policy.check(request(List.of()))).isNotBlank();
    }

    /** 输出契约未通过时拒绝。 */
    @Test
    void shouldRejectWhenContractViolated() {
        AgentStepResult step = new AgentStepResult(
                1, "paper_trade_review", AgentStepResult.Status.SUCCEEDED, "{}", null,
                Map.of("outputContract", "VIOLATED", "outputContractReason", "bad"));

        assertThat(policy.check(request(List.of(step)))).contains("输出契约");
    }

    /** 空批次且契约通过时允许。 */
    @Test
    void shouldAllowEmptyBatchWhenContractPassed() {
        AgentStepResult step = new AgentStepResult(
                1, "paper_trade_review", AgentStepResult.Status.SUCCEEDED, "{\"decisions\":[]}", null,
                Map.of("outputContract", "PASSED", "decisionCount", 0));

        assertThat(policy.check(request(List.of(step)))).isNull();
    }

    /** 非空批次通过。 */
    @Test
    void shouldAllowNonEmptyBatch() {
        AgentStepResult step = new AgentStepResult(
                1, "paper_trade_review", AgentStepResult.Status.SUCCEEDED,
                "{\"decisions\":[{\"action\":\"hold\"}]}", null,
                Map.of("outputContract", "PASSED", "decisionCount", 1));

        assertThat(policy.check(request(List.of(step)))).isNull();
    }

    /** 构造完成请求。 */
    private CompletionRequest request(List<AgentStepResult> steps) {
        AgentRunContext context = new AgentRunContext(
                "run-1", AgentScenarioId.PAPER_TRADER, "chat", null, null, null, null, Map.of());
        AgentRunRequest request = new AgentRunRequest("goal", context, Map.of());
        AgentScenarioProfile profile = new AgentScenarioProfile(
                AgentScenarioId.PAPER_TRADER, "test", Set.of("paper_trade_review"), Set.of(),
                3, 3, "trade_decision_batch", "paper-batch");
        return new CompletionRequest(request, profile, steps);
    }
}
