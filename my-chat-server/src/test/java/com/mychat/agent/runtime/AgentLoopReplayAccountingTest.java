package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** 幂等 journal 回放步骤的记账：token 计入总账，但工具调用次数不重复累计。 */
class AgentLoopReplayAccountingTest {

    /** 回放步骤不应让 metrics.toolCalls 变大，token 仍计入总账。 */
    @Test
    void shouldNotCountToolCallsForReplayedSteps() {
        AgentStepResult replay = new AgentStepResult(1, "write", AgentStepResult.Status.SUCCEEDED,
                "replayed", null,
                Map.of("toolCalls", 1, "promptTokens", 10, "completionTokens", 5, "tokenUsage", 15));
        AgentLoop loop = loop(replay);
        AtomicInteger decisions = new AtomicInteger();

        AgentRunResult result = loop.run(request(), profile(Set.of("write"), 3, 3), context ->
                decisions.incrementAndGet() == 1
                        ? AgentDecision.action("write", "x", Map.of())
                        : AgentDecision.finish("ok"));

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.SUCCEEDED);
        assertThat(result.steps()).hasSize(1);
        assertThat(result.metrics()).containsEntry("toolCalls", 0);
        assertThat(result.metrics()).containsEntry("tokenUsage", 15);
    }

    /** 创建总是回放同一步骤的执行日志。 */
    private ActionExecutionJournal journal(AgentStepResult replay) {
        return new ActionExecutionJournal() {
            /** 直接返回已完成步骤，模拟恢复时回放。 */
            @Override
            public Preparation prepare(AgentRunRequest request, AgentDecision decision,
                                       AgentAction action, int stepIndex) {
                return new Preparation("replay-key", new AgentStepResult(
                        1, replay.actionId(), replay.status(), replay.observation(),
                        replay.errorMessage(), replay.metadata()), null);
            }

            /** 回放路径不会请求审批。 */
            @Override
            public void requestApproval(AgentRunRequest request, AgentDecision decision,
                                        AgentAction action, int stepIndex, String idempotencyKey) {
            }

            /** 回放路径无需批准。 */
            @Override
            public boolean isApproved(AgentRunRequest request, int stepIndex, String actionId) {
                return true;
            }
        };
    }

    /** 创建待测循环。 */
    private AgentLoop loop(AgentStepResult replay) {
        return new AgentLoop(
                new ActionRegistry(List.of(new AgentActionHandler() {
                    /** 回放路径不会真正执行，动作描述只需注册。 */
                    @Override
                    public AgentAction action() {
                        return new AgentAction("write", "write", "{}", "text",
                                AgentAction.SideEffectLevel.REVERSIBLE_WRITE);
                    }

                    /** 若被调用则视为回放失效。 */
                    @Override
                    public AgentStepResult handle(AgentRunRequest request, AgentDecision decision,
                                                  int stepIndex) {
                        throw new IllegalStateException("回放路径不应执行动作");
                    }
                })),
                new AnswerPolicyRegistry(List.of(new DirectAnswerPolicy())),
                new LoopGuard(),
                List.of(),
                journal(replay),
                new NoopControl(),
                new com.mychat.config.AgentApprovalProperties());
    }

    /** 测试请求。 */
    private AgentRunRequest request() {
        AgentRunContext context = new AgentRunContext("run", AgentScenarioId.MAIN_CHAT,
                "conversation", "user", null, null, null, Map.of());
        return new AgentRunRequest("goal", context, Map.of());
    }

    /** 测试 Profile。 */
    private AgentScenarioProfile profile(Set<String> actions, int maxSteps, int maxToolCalls) {
        return new AgentScenarioProfile(AgentScenarioId.MAIN_CHAT, "test", actions, Set.of(),
                maxSteps, maxToolCalls, "text", "direct");
    }

    /** 不提供外部取消的控制器。 */
    private static final class NoopControl implements AgentRunControl {

        /** 测试不提供外部取消。 */
        @Override
        public boolean isCancelled(String runId) {
            return false;
        }

        /** 测试无需取消持久化。 */
        @Override
        public void cancel(String runId) {
        }
    }
}
