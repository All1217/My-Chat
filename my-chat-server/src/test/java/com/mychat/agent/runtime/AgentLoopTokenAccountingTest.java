package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** AgentLoop 的 token 记账、预算开关与恢复累计。 */
class AgentLoopTokenAccountingTest {

    /** Planner 与 Worker 的 usage 都应落入步骤与运行指标。 */
    @Test
    void shouldAccumulatePlannerAndWorkerTokens() {
        Map<String, Object> workerMetadata = new LinkedHashMap<>();
        workerMetadata.put("promptTokens", 100);
        workerMetadata.put("completionTokens", 20);
        workerMetadata.put("tokenUsage", 120);
        workerMetadata.put("modelName", "worker-model");
        workerMetadata.put("toolCalls", 1);
        AgentLoop loop = loop(List.of(handler("read", workerMetadata)));
        DecisionEngine engine = context -> {
            context.usageSink().record(50, 10, "planner-model");
            return context.completedSteps().isEmpty()
                    ? AgentDecision.action("read", "step", Map.of())
                    : AgentDecision.finish("done");
        };

        AgentRunResult result = loop.run(
                request(Map.of()), profile(Set.of("read"), 3, 3), engine);

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(result.metrics()).containsEntry("terminationReason", "DECISION_FINISH");
        assertThat(number(result.metrics().get("tokenUsage"))).isEqualTo(240);
        assertThat(result.steps()).hasSize(1);
        assertThat(number(result.steps().get(0).metadata().get("promptTokens"))).isEqualTo(150);
        assertThat(number(result.steps().get(0).metadata().get("completionTokens"))).isEqualTo(30);
        assertThat(number(result.steps().get(0).metadata().get("tokenUsage"))).isEqualTo(180);
        assertThat(result.steps().get(0).metadata()).containsEntry("modelName", "worker-model");
        assertThat(String.valueOf(result.metrics().get("modelName"))).isNotBlank();
    }

    /** 只有显式开启 enforceTokens 时才用 token 预算熔断。 */
    @Test
    void shouldOnlyEnforceTokenBudgetWhenEnabled() {
        AgentLoop loop = loop(List.of(handler("read", Map.of("toolCalls", 1))));
        DecisionEngine engine = context -> {
            context.usageSink().record(60, 0, "m");
            return AgentDecision.action("read", "step-" + context.nextStepIndex(), Map.of());
        };

        AgentRunResult enforced = loop.run(
                request(Map.of("maxTokens", 100L, "enforceTokens", true)),
                profile(Set.of("read"), 5, 10), engine);
        AgentRunResult notEnforced = loop.run(
                request(Map.of("maxTokens", 100L)),
                profile(Set.of("read"), 2, 10), engine);

        assertThat(enforced.status()).isEqualTo(AgentRunResult.Status.BUDGET_EXHAUSTED);
        assertThat(enforced.metrics()).containsEntry("terminationReason", "TOKEN_BUDGET");
        assertThat(notEnforced.status()).isEqualTo(AgentRunResult.Status.BUDGET_EXHAUSTED);
        assertThat(notEnforced.metrics()).containsEntry("terminationReason", "STEP_BUDGET");
    }

    /** 恢复时已完成步骤的 token 不应被重置。 */
    @Test
    void shouldKeepCompletedStepTokensOnResume() {
        AgentLoop loop = loop(List.of(handler("read", Map.of("toolCalls", 0))));
        AgentStepResult completed = new AgentStepResult(
                1, "read", AgentStepResult.Status.SUCCEEDED, "checkpoint", null,
                Map.of("promptTokens", 80, "completionTokens", 20, "tokenUsage", 100));
        DecisionEngine engine = context -> {
            context.usageSink().record(10, 5, "m");
            return AgentDecision.finish("resumed");
        };

        AgentRunResult result = loop.run(
                request(Map.of()), profile(Set.of("read"), 3, 3), engine, List.of(completed));

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(number(result.metrics().get("tokenUsage"))).isEqualTo(115);
        assertThat(result.metrics()).containsEntry("terminationReason", "DECISION_FINISH");
    }

    /** 恢复时已有 Run 级 token 基线，不应再把 completedSteps 的 token 重复相加。 */
    @Test
    void shouldUseResumeBaselineInsteadOfDoubleCounting() {
        AgentLoop loop = loop(List.of(handler("read", Map.of("toolCalls", 0))));
        AgentStepResult completed = new AgentStepResult(
                1, "read", AgentStepResult.Status.SUCCEEDED, "checkpoint", null,
                Map.of("promptTokens", 80, "completionTokens", 20, "tokenUsage", 100));
        DecisionEngine engine = context -> {
            context.usageSink().record(10, 5, "resume-model");
            return AgentDecision.finish("resumed");
        };
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("resumePromptTokens", 100L);
        parameters.put("resumeCompletionTokens", 50L);
        parameters.put("resumeModelName", "baseline-model");

        AgentRunResult result = loop.run(
                request(parameters), profile(Set.of("read"), 3, 3), engine, List.of(completed));

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(number(result.metrics().get("tokenUsage"))).isEqualTo(165);
        assertThat(result.steps()).hasSize(1);
    }

    /** 创建待测循环。 */
    private AgentLoop loop(List<AgentActionHandler> handlers) {
        return new AgentLoop(
                new ActionRegistry(handlers),
                new AnswerPolicyRegistry(List.of(new DirectAnswerPolicy())),
                new LoopGuard(),
                List.of(),
                journal(),
                runControl(),
                new com.mychat.config.AgentApprovalProperties());
    }

    /** 创建不持久化的测试执行日志。 */
    private ActionExecutionJournal journal() {
        return new ActionExecutionJournal() {
            @Override
            public Preparation prepare(AgentRunRequest request, AgentDecision decision,
                                       AgentAction action, int stepIndex) {
                return new Preparation("test-key", null, null);
            }

            @Override
            public void requestApproval(AgentRunRequest request, AgentDecision decision,
                                        AgentAction action, int stepIndex, String idempotencyKey) {
            }

            @Override
            public boolean isApproved(AgentRunRequest request, int stepIndex, String actionId) {
                return false;
            }
        };
    }

    /** 创建不提供外部取消的控制器。 */
    private AgentRunControl runControl() {
        return new AgentRunControl() {
            @Override
            public boolean isCancelled(String runId) {
                return false;
            }

            @Override
            public void cancel(String runId) {
            }
        };
    }

    /** 创建固定元数据的 Fake Action。 */
    private AgentActionHandler handler(String id, Map<String, Object> metadata) {
        return new AgentActionHandler() {
            @Override
            public AgentAction action() {
                return new AgentAction(id, id, "{}", "text",
                        AgentAction.SideEffectLevel.READ_ONLY);
            }

            @Override
            public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
                return new AgentStepResult(stepIndex, id, AgentStepResult.Status.SUCCEEDED,
                        "observation-" + stepIndex, null, metadata);
            }
        };
    }

    /** 创建测试请求。 */
    private AgentRunRequest request(Map<String, Object> parameters) {
        AgentRunContext context = new AgentRunContext("run", AgentScenarioId.MAIN_CHAT,
                "conversation", "user", null, null, null, Map.of());
        return new AgentRunRequest("goal", context, parameters);
    }

    /** 创建测试 Profile。 */
    private AgentScenarioProfile profile(Set<String> actions, int maxSteps, int maxToolCalls) {
        return new AgentScenarioProfile(AgentScenarioId.MAIN_CHAT, "test", actions, Set.of(),
                maxSteps, maxToolCalls, "text", "direct");
    }

    /** 安全读取数值。 */
    private int number(Object value) {
        return value instanceof Number number ? number.intValue() : 0;
    }
}
