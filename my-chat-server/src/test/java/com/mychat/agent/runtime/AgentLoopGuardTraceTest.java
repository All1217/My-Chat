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

/** AgentLoop 守卫命中时 GUARDRAIL Span 的回归测试。 */
class AgentLoopGuardTraceTest {

    /** 守卫命中必须发且只发一条 GUARDRAIL Span，并带规则、动作与失败码。 */
    @Test
    void shouldPublishSingleGuardrailSpanOnRepeat() {
        RecordingListener trace = new RecordingListener();
        AgentLoop loop = loop(trace);
        AgentDecision repeated = AgentDecision.action("read", "same", Map.of());

        AgentRunResult result = loop.run(request(), profile(), context -> repeated);

        assertThat(result.status()).isEqualTo(AgentRunResult.Status.PAUSED);
        assertThat(result.metrics()).containsEntry("failureCode", "GUARD_PAUSED");
        assertThat(trace.events).hasSize(1);
        AgentTraceEvent event = trace.events.get(0);
        assertThat(event.type()).isEqualTo(AgentTraceEvent.Type.GUARDRAIL);
        assertThat(event.stepId()).isEqualTo("run-guard-2");
        assertThat(event.name()).isEqualTo("REPEAT_ACTION");
        assertThat(event.metadata())
                .containsEntry("scenario", "MAIN_CHAT")
                .containsEntry("rule", "REPEAT_ACTION")
                .containsEntry("actionId", "read")
                .containsEntry("failureCode", "GUARD_PAUSED");
    }

    /** 创建带记录型 Trace 监听器的循环。 */
    private AgentLoop loop(AgentTraceListener listener) {
        return new AgentLoop(
                new ActionRegistry(List.of(handler("read"))),
                new AnswerPolicyRegistry(List.of(new DirectAnswerPolicy())),
                new LoopGuard(),
                List.of(),
                journal(),
                runControl(),
                new AgentApprovalProperties(),
                new ActionOutputContractRegistry(List.of()),
                new AgentTracePublisher(List.of(listener)));
    }

    /** 只读动作 handler。 */
    private AgentActionHandler handler(String id) {
        return new AgentActionHandler() {
            /** 返回只读动作描述。 */
            @Override
            public AgentAction action() {
                return new AgentAction(id, id, "{}", "text",
                        AgentAction.SideEffectLevel.READ_ONLY);
            }

            /** 每次返回不同观察，避免触发「无新增信息」规则。 */
            @Override
            public AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex) {
                return new AgentStepResult(stepIndex, id, AgentStepResult.Status.SUCCEEDED,
                        "observation-" + stepIndex, null, Map.of("toolCalls", 1));
            }
        };
    }

    /** 测试执行日志：直接放行。 */
    private ActionExecutionJournal journal() {
        return new ActionExecutionJournal() {
            /** 放行。 */
            @Override
            public Preparation prepare(AgentRunRequest request, AgentDecision decision,
                                       AgentAction action, int stepIndex) {
                return new Preparation("test-key", null, null);
            }

            /** 测试无需审批。 */
            @Override
            public void requestApproval(AgentRunRequest request, AgentDecision decision,
                                        AgentAction action, int stepIndex, String idempotencyKey) {
            }

            /** 测试不依赖审批。 */
            @Override
            public boolean isApproved(AgentRunRequest request, int stepIndex, String actionId) {
                return false;
            }
        };
    }

    /** 永不取消。 */
    private AgentRunControl runControl() {
        return new AgentRunControl() {
            /** 永不取消。 */
            @Override
            public boolean isCancelled(String runId) {
                return false;
            }

            /** 无需实现。 */
            @Override
            public void cancel(String runId) {
            }
        };
    }

    /** 测试请求。 */
    private AgentRunRequest request() {
        AgentRunContext context = new AgentRunContext("run", AgentScenarioId.MAIN_CHAT,
                "conversation", "user", null, null, null, Map.of());
        return new AgentRunRequest("goal", context, Map.of());
    }

    /** 测试 Profile。 */
    private AgentScenarioProfile profile() {
        return new AgentScenarioProfile(AgentScenarioId.MAIN_CHAT, "test",
                Set.of("read"), Set.of(), 4, 4, "text", "direct");
    }

    /** 记录所有 Trace 事件。 */
    private static final class RecordingListener implements AgentTraceListener {

        private final List<AgentTraceEvent> events = new ArrayList<>();

        /** 收集事件。 */
        @Override
        public void onTrace(AgentTraceEvent event) {
            events.add(event);
        }
    }
}
