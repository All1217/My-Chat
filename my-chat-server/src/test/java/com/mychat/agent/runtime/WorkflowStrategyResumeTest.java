package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 工作流策略恢复入口的签名与委托行为。 */
class WorkflowStrategyResumeTest {

    /** 未覆写恢复方法的策略必须显式失败，避免静默从第一步重放。 */
    @Test
    void defaultStrategyShouldRejectResumeInsteadOfReplaying() {
        AgentRunResult expected = result();
        WorkflowStrategy strategy = new WorkflowStrategy() {
            /** 策略 ID。 */
            @Override
            public String id() {
                return "test";
            }

            /** 旧入口。 */
            @Override
            public AgentRunResult run(AgentRunRequest request, AgentScenarioProfile profile) {
                return expected;
            }
        };

        assertThatThrownBy(() -> strategy.run(request(), profile(), List.of(step())))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("不支持恢复");
    }

    /** AbstractLoopStrategy 应把已完成步骤透传给 AgentLoop。 */
    @Test
    void abstractLoopStrategyShouldForwardCompletedSteps() {
        AgentLoop loop = mock(AgentLoop.class);
        DecisionEngine decisionEngine = mock(DecisionEngine.class);
        WorkflowRunner runner = new WorkflowRunner(List.of(new OrchestratorWorkersStrategy(loop, decisionEngine)));
        AgentRunRequest request = request();
        AgentScenarioProfile profile = profile();
        List<AgentStepResult> steps = List.of(step());
        AgentRunResult expected = result();
        when(loop.run(request, profile, decisionEngine, steps)).thenReturn(expected);

        AgentRunResult actual = runner.run("orchestrator-workers", request, profile, steps);

        assertThat(actual).isSameAs(expected);
        verify(loop).run(request, profile, decisionEngine, steps);
    }

    /** 创建测试 Profile。 */
    private AgentScenarioProfile profile() {
        return new AgentScenarioProfile(
                AgentScenarioId.MAIN_CHAT, "test", Set.of("general"), Set.of(),
                3, 3, "text", "direct", "orchestrator-workers", "ephemeral", "default", "none");
    }

    /** 创建测试请求。 */
    private AgentRunRequest request() {
        AgentRunContext context = new AgentRunContext(
                "run-1", AgentScenarioId.MAIN_CHAT, "chat", null, null, null, null, Map.of());
        return new AgentRunRequest("goal", context, Map.of());
    }

    /** 创建已完成步骤。 */
    private AgentStepResult step() {
        return new AgentStepResult(1, "general", AgentStepResult.Status.SUCCEEDED,
                "observation-1", null, Map.of("toolCalls", 1));
    }

    /** 创建预期结果。 */
    private AgentRunResult result() {
        return new AgentRunResult(AgentRunResult.Status.SUCCEEDED, "done",
                List.of(step()), null, Map.of());
    }
}
