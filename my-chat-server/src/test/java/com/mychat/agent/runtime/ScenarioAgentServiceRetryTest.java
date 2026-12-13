package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.context.ScenarioContextFactory;
import com.mychat.config.AgentBudgetProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 场景重试：只有「可重试失败 + 无写动作成功」才允许再跑一次。 */
class ScenarioAgentServiceRetryTest {

    private AgentRuntime runtime;
    private ActionRegistry actionRegistry;
    private AgentActionHandler handler;
    private ScenarioAgentService service;

    @BeforeEach
    void setUp() {
        runtime = mock(AgentRuntime.class);
        actionRegistry = mock(ActionRegistry.class);
        handler = mock(AgentActionHandler.class);
        ScenarioProfileRegistry profiles = mock(ScenarioProfileRegistry.class);
        when(profiles.require(AgentScenarioId.MARKET_ANALYSIS)).thenReturn(profile());
        when(actionRegistry.contains("market_research")).thenReturn(true);
        when(actionRegistry.require("market_research")).thenReturn(handler);
        when(handler.action()).thenReturn(new AgentAction("market_research", "research", "{}",
                "text", AgentAction.SideEffectLevel.REVERSIBLE_WRITE));
        service = new ScenarioAgentService(runtime, profiles, new ScenarioContextFactory(),
                new AgentBudgetProperties(), actionRegistry);
    }

    /** 可重试失败且无副作用 → 第二次成功。 */
    @Test
    void retriesWhenFailedWithoutSideEffect() {
        when(runtime.run(any()))
                .thenReturn(failure())
                .thenReturn(success());
        AgentRunResult result = service.run(command(new ScenarioAgentService.Retry(2, 0)));

        verify(runtime, times(2)).run(any());
        assertThat(result.status()).isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(result.metrics()).containsEntry("scenarioAttempts", 2);
    }

    /** 已有写动作成功 → 不重试。 */
    @Test
    void doesNotRetryAfterWriteSideEffect() {
        when(runtime.run(any())).thenReturn(failureWithWriteStep());
        AgentRunResult result = service.run(command(new ScenarioAgentService.Retry(3, 0)));

        verify(runtime, times(1)).run(any());
        assertThat(result.status()).isEqualTo(AgentRunResult.Status.FAILED);
    }

    /** 尝试次数为 1 → 不重试。 */
    @Test
    void doesNotRetryWhenDisabled() {
        when(runtime.run(any())).thenReturn(failure());
        AgentRunResult result = service.run(command(ScenarioAgentService.Retry.NONE));

        verify(runtime, times(1)).run(any());
        assertThat(result.status()).isEqualTo(AgentRunResult.Status.FAILED);
    }

    /** 不可重试的失败码（预算耗尽）→ 不重试。 */
    @Test
    void doesNotRetryBudgetExhausted() {
        when(runtime.run(any())).thenReturn(new AgentRunResult(
                AgentRunResult.Status.FAILED, "", List.of(), "budget", Map.of(
                "failureCode", "STEP_BUDGET")));
        service.run(command(new ScenarioAgentService.Retry(3, 0)));

        verify(runtime, times(1)).run(any());
    }

    /** 构造命令。 */
    private static ScenarioAgentService.ScenarioRunCommand command(
            ScenarioAgentService.Retry retry) {
        return new ScenarioAgentService.ScenarioRunCommand(
                AgentScenarioId.MARKET_ANALYSIS, "分析市场", "chat", null, "job-1", null,
                "证据可追溯", Map.of(), retry);
    }

    /** 可重试失败、无步骤。 */
    private static AgentRunResult failure() {
        return new AgentRunResult(AgentRunResult.Status.FAILED, "", List.of(), "bad",
                Map.of("failureCode", "DECISION_ERROR"));
    }

    /** 失败但已有写动作成功。 */
    private static AgentRunResult failureWithWriteStep() {
        AgentStepResult step = new AgentStepResult(1, "market_research",
                AgentStepResult.Status.SUCCEEDED, "done", "", Map.of());
        return new AgentRunResult(AgentRunResult.Status.FAILED, "", List.of(step), "bad",
                Map.of("failureCode", "DECISION_ERROR"));
    }

    /** 成功结果。 */
    private static AgentRunResult success() {
        return new AgentRunResult(AgentRunResult.Status.SUCCEEDED, "ok", List.of(), null, Map.of());
    }

    /** 测试用场景声明。 */
    private static AgentScenarioProfile profile() {
        return AgentScenarioProfile.builder(AgentScenarioId.MARKET_ANALYSIS)
                .allowedActions(Set.of("market_research"))
                .allowedTools(Set.of())
                .maxSteps(3)
                .maxToolCalls(2)
                .build();
    }
}
