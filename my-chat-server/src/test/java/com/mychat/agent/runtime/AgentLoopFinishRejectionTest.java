package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.trace.AgentTraceEvent;
import com.mychat.agent.trace.AgentTraceListener;
import com.mychat.agent.trace.AgentTracePublisher;
import com.mychat.config.AgentApprovalProperties;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 角色扮演 finish 被拒：每次拒绝发 GUARDRAIL Span，超限以 DECISION_ERROR 终止并带细分。 */
class AgentLoopFinishRejectionTest {

    /** 连续 4 次 finish 被拒后终止，Span 唯一且带 failureDetailCode/originAttempt。 */
    @Test
    void shouldRejectFinishAndEmitGuardrailSpans() {
        RecordingListener trace = new RecordingListener();
        AgentLoop loop = new AgentLoop(
                new ActionRegistry(List.of(roleplayHandler())),
                new AnswerPolicyRegistry(List.of(new DirectAnswerPolicy(),
                        new RoleplayAnswerPolicy())),
                new LoopGuard(),
                List.of(),
                new ActionExecutionJournal() {
                    /** 放行。 */
                    @Override
                    public Preparation prepare(AgentRunRequest request, AgentDecision decision,
                                               AgentAction action, int stepIndex) {
                        return new Preparation("test-key", null, null);
                    }

                    /** 测试无需审批。 */
                    @Override
                    public void requestApproval(AgentRunRequest request, AgentDecision decision,
                                                AgentAction action, int stepIndex,
                                                String idempotencyKey) {
                    }

                    /** 测试不依赖审批。 */
                    @Override
                    public boolean isApproved(AgentRunRequest request, int stepIndex, String actionId) {
                        return false;
                    }
                },
                new AgentRunControl() {
                    /** 永不取消。 */
                    @Override
                    public boolean isCancelled(String runId) {
                        return false;
                    }

                    /** 测试不取消。 */
                    @Override
                    public void cancel(String runId) {
                    }
                },
                new AgentApprovalProperties(),
                new ActionOutputContractRegistry(List.of()),
                new AgentTracePublisher(List.of(trace)));
        AgentScenarioProfile profile = new AgentScenarioProfile(
                AgentScenarioId.ROLEPLAY, "eval", Set.of("roleplay"), Set.of(),
                4, 1, "text", "roleplay");
        AgentRunContext context = new AgentRunContext("run-finish", AgentScenarioId.ROLEPLAY,
                "conv-1", null, null, null, "sess-1", Map.of());
        AgentRunRequest request = new AgentRunRequest("你好", context, Map.of());

        AgentRunResult result = loop.run(request, profile,
                ctx -> AgentDecision.finish("已回复"));

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.FAILED);
        assertThat(result.metrics())
                .containsEntry("failureCode", "DECISION_ERROR")
                .containsEntry("terminationReason", "DECISION_ERROR")
                .containsEntry("failureDetailCode", "ROLEPLAY_FINISH_REJECTED")
                .containsEntry("originAttempt", 4)
                .containsEntry("finishRejections", 4);
        assertThat(result.errorMessage()).contains("未调用 roleplay 动作");
        assertThat(trace.events).hasSize(4);
        for (int i = 0; i < trace.events.size(); i++) {
            AgentTraceEvent event = trace.events.get(i);
            assertThat(event.type()).isEqualTo(AgentTraceEvent.Type.GUARDRAIL);
            assertThat(event.stepId()).isEqualTo("run-finish-finish-reject-" + (i + 1));
            assertThat(event.name()).isEqualTo("FINISH_REJECTED");
            assertThat(event.metadata())
                    .containsEntry("rule", "FINISH_REJECTED")
                    .containsEntry("rejections", i + 1);
        }
        assertThat(trace.events.get(3).metadata()).containsEntry("failureCode", "DECISION_ERROR");
    }

    /** 角色扮演动作 handler（本用例不会调到）。 */
    private AgentActionHandler roleplayHandler() {
        return new AgentActionHandler() {
            /** 返回 roleplay 动作。 */
            @Override
            public AgentAction action() {
                return new AgentAction("roleplay", "角色回复", "{}", "text",
                        AgentAction.SideEffectLevel.READ_ONLY);
            }

            /** 返回非空回复。 */
            @Override
            public AgentStepResult handle(AgentRunRequest request, AgentDecision decision,
                                          int stepIndex) {
                return new AgentStepResult(stepIndex, "roleplay",
                        AgentStepResult.Status.SUCCEEDED, "回复", null, Map.of());
            }
        };
    }

    /** 记录型监听器。 */
    private static final class RecordingListener implements AgentTraceListener {

        private final List<AgentTraceEvent> events = new ArrayList<>();

        /** 收集事件。 */
        @Override
        public void onTrace(AgentTraceEvent event) {
            events.add(event);
        }
    }
}
