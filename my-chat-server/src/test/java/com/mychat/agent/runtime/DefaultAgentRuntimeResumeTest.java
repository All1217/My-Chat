package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.persistence.AgentCheckpoint;
import com.mychat.agent.persistence.AgentRunRepository;
import com.mychat.agent.quality.AgentQualityPolicy;
import com.mychat.agent.quality.AgentQualityPolicyRegistry;
import com.mychat.config.AgentApprovalProperties;
import com.mychat.entity.po.AgentRun;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** DefaultAgentRuntime.resume 走统一策略层并从 checkpoint 续跑。 */
class DefaultAgentRuntimeResumeTest {

    /** 终态 Run 不允许恢复。 */
    @Test
    void shouldRejectTerminalRun() {
        AgentRunRepository repository = mock(AgentRunRepository.class);
        AgentRun run = new AgentRun();
        run.setId("run-1");
        run.setStatus("SUCCEEDED");
        when(repository.require("run-1")).thenReturn(run);
        DefaultAgentRuntime runtime = new DefaultAgentRuntime(
                mock(ScenarioProfileRegistry.class),
                mock(WorkflowRunner.class),
                mock(AgentQualityPolicyRegistry.class),
                repository,
                mock(AgentRunControl.class));

        assertThatThrownBy(() -> runtime.resume("run-1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("终态");
    }

    /** 非终态 Run 应把已完成步骤与 token 基线交给 WorkflowRunner。 */
    @Test
    void shouldResumeThroughWorkflowRunnerWithCompletedStepsAndBaseline() {
        ScenarioProfileRegistry profiles = mock(ScenarioProfileRegistry.class);
        WorkflowRunner workflowRunner = mock(WorkflowRunner.class);
        AgentQualityPolicyRegistry qualityPolicies = mock(AgentQualityPolicyRegistry.class);
        AgentRunRepository repository = mock(AgentRunRepository.class);
        AgentRunControl runControl = mock(AgentRunControl.class);
        AgentScenarioProfile profile = profile();
        AgentRunRequest request = request();
        List<AgentStepResult> steps = List.of(step(1), step(2));
        AgentRunResult expected = new AgentRunResult(
                AgentRunResult.Status.SUCCEEDED, "done", steps, null, Map.of());
        AgentRun run = run("PAUSED");
        AgentQualityPolicy policy = mock(AgentQualityPolicy.class);
        when(repository.require("run-1")).thenReturn(run);
        when(repository.loadCheckpoint("run-1"))
                .thenReturn(new AgentCheckpoint(request, steps));
        when(profiles.require(AgentScenarioId.MAIN_CHAT)).thenReturn(profile);
        when(workflowRunner.run(eq(profile.workflowStrategy()), any(AgentRunRequest.class),
                eq(profile), eq(steps))).thenReturn(expected);
        when(qualityPolicies.require(profile.qualityPolicy())).thenReturn(policy);
        when(policy.evaluate(any(AgentRunRequest.class), eq(expected))).thenReturn(expected);
        DefaultAgentRuntime runtime = new DefaultAgentRuntime(
                profiles, workflowRunner, qualityPolicies, repository, runControl);

        AgentRunResult actual = runtime.resume("run-1");

        assertThat(actual).isSameAs(expected);
        ArgumentCaptor<AgentRunRequest> requestCaptor =
                ArgumentCaptor.forClass(AgentRunRequest.class);
        verify(workflowRunner).run(eq(profile.workflowStrategy()), requestCaptor.capture(),
                eq(profile), eq(steps));
        assertThat(requestCaptor.getValue().parameters())
                .containsEntry("resumePromptTokens", 100L)
                .containsEntry("resumeCompletionTokens", 50L)
                .containsEntry("resumeModelName", "baseline-model");
        verify(qualityPolicies).require(profile.qualityPolicy());
        verify(policy).evaluate(any(AgentRunRequest.class), eq(expected));
    }

    /** 端到端恢复：真实 WorkflowRunner + AgentLoop，从第 3 步继续且不重放已完成动作。 */
    @Test
    void shouldResumeEndToEndWithoutReplayingCompletedSteps() {
        ScenarioProfileRegistry profiles = mock(ScenarioProfileRegistry.class);
        AgentRunRepository repository = mock(AgentRunRepository.class);
        AgentQualityPolicyRegistry qualityPolicies = mock(AgentQualityPolicyRegistry.class);
        AgentQualityPolicy policy = mock(AgentQualityPolicy.class);
        AgentScenarioProfile profile = profile();
        AgentRunRequest request = request();
        List<AgentStepResult> steps = List.of(step(1), step(2));
        when(profiles.require(AgentScenarioId.MAIN_CHAT)).thenReturn(profile);
        when(repository.require("run-1")).thenReturn(run("PAUSED"));
        when(repository.loadCheckpoint("run-1"))
                .thenReturn(new AgentCheckpoint(request, steps));
        when(qualityPolicies.require(profile.qualityPolicy())).thenReturn(policy);
        when(policy.evaluate(any(AgentRunRequest.class), any(AgentRunResult.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        AtomicInteger executed = new AtomicInteger();
        AgentLoop loop = new AgentLoop(
                new ActionRegistry(List.of(handler(executed))),
                new AnswerPolicyRegistry(List.of(new DirectAnswerPolicy())),
                new LoopGuard(),
                List.of(),
                new ProceedJournal(),
                new NoopRunControl(),
                new AgentApprovalProperties());
        DecisionEngine engine = context -> {
            context.usageSink().record(10, 5, "resume-model");
            return AgentDecision.finish("done");
        };
        WorkflowRunner runner = new WorkflowRunner(List.of(new OrchestratorWorkersStrategy(loop, engine)));
        DefaultAgentRuntime runtime = new DefaultAgentRuntime(
                profiles, runner, qualityPolicies, repository, mock(AgentRunControl.class));

        AgentRunResult result = runtime.resume("run-1");

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(result.steps()).hasSize(2);
        assertThat(executed.get()).isZero();
        assertThat(number(result.metrics().get("tokenUsage"))).isEqualTo(165);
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

    /** 创建带 token 基线的 Run。 */
    private AgentRun run(String status) {
        AgentRun run = new AgentRun();
        run.setId("run-1");
        run.setStatus(status);
        run.setInputTokens(100L);
        run.setOutputTokens(50L);
        run.setTotalTokens(150L);
        run.setModelName("baseline-model");
        return run;
    }

    /** 创建已完成步骤。 */
    private AgentStepResult step(int index) {
        return new AgentStepResult(index, "general", AgentStepResult.Status.SUCCEEDED,
                "observation-" + index, null,
                Map.of("toolCalls", 1, "promptTokens", 40, "completionTokens", 10,
                        "tokenUsage", 50));
    }

    /** 创建计数用的 Fake Action。 */
    private AgentActionHandler handler(AtomicInteger executed) {
        return new AgentActionHandler() {
            /** 只读动作描述。 */
            @Override
            public AgentAction action() {
                return new AgentAction("general", "general", "{}", "text",
                        AgentAction.SideEffectLevel.READ_ONLY);
            }

            /** 统计是否发生重放。 */
            @Override
            public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
                executed.incrementAndGet();
                return new AgentStepResult(stepIndex, "general", AgentStepResult.Status.SUCCEEDED,
                        "run", null, Map.of("toolCalls", 1));
            }
        };
    }

    /** 安全读取数值。 */
    private int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }

    /** 放行执行日志。 */
    private static final class ProceedJournal implements ActionExecutionJournal {

        /** 放行。 */
        @Override
        public Preparation prepare(AgentRunRequest request, AgentDecision decision,
                                   AgentAction action, int stepIndex) {
            return new Preparation("key", null, null);
        }

        /** 不触发审批。 */
        @Override
        public void requestApproval(AgentRunRequest request, AgentDecision decision,
                                    AgentAction action, int stepIndex, String idempotencyKey) {
        }

        /** 默认未批准。 */
        @Override
        public boolean isApproved(AgentRunRequest request, int stepIndex, String actionId) {
            return false;
        }
    }

    /** 不提供取消。 */
    private static final class NoopRunControl implements AgentRunControl {

        /** 永不取消。 */
        @Override
        public boolean isCancelled(String runId) {
            return false;
        }

        /** 无需实现。 */
        @Override
        public void cancel(String runId) {
        }
    }
}
