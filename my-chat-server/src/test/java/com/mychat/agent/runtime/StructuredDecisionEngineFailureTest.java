package com.mychat.agent.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.eval.StubChatModel;
import com.mychat.agent.trace.AgentTraceEvent;
import com.mychat.agent.trace.AgentTraceListener;
import com.mychat.agent.trace.AgentTracePublisher;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 结构化决策失败诊断：失败 attempt 落 failureKind 与脱敏 rawOutputPreview，成功不存原文。 */
class StructuredDecisionEngineFailureTest {

    /** 两次解析失败：仅 FAILED attempt 带 rawOutputPreview/failureKind，不落公开轨迹。 */
    @Test
    void shouldAttachFailureKindAndPreviewOnlyToFailedAttempts() {
        StubChatModel model = new StubChatModel(List.of(
                new StubChatModel.ScriptedTurn("not-json-output", 10, 5, "stub-model"),
                new StubChatModel.ScriptedTurn("api_key=sk-secret-value still-not-json", 10, 5, "stub-model")));
        RecordingListener trace = new RecordingListener();
        StructuredDecisionEngine engine = engine(model, trace);

        assertThatThrownBy(() -> engine.decide(context()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("决策输出两次校验失败");

        List<AgentTraceEvent> failed = trace.events.stream()
                .filter(event -> event.status() == AgentStepResult.Status.FAILED).toList();
        assertThat(failed).hasSize(2);
        assertThat(failed).allSatisfy(event -> {
            assertThat(event.metadata()).containsEntry("failureKind", "PLANNER_PARSE")
                    .containsEntry("attemptStep", 1);
            assertThat(String.valueOf(event.metadata().get("rawOutputPreview"))).isNotBlank();
        });
        assertThat(String.valueOf(failed.get(0).metadata().get("rawOutputPreview")))
                .contains("not-json-output");
        String secondPreview = String.valueOf(failed.get(1).metadata().get("rawOutputPreview"));
        assertThat(secondPreview).contains("still-not-json").doesNotContain("sk-secret-value");
        assertThat(trace.events).hasSize(4);
    }

    /** 成功 attempt 不保存原始输出（rawOutputPreview 缺失），模型名落 metadata。 */
    @Test
    void shouldNotStoreRawOutputOnSuccess() {
        StubChatModel model = new StubChatModel(List.of(new StubChatModel.ScriptedTurn(
                "{\"actionId\":\"\",\"instruction\":\"\",\"parameters\":{},\"finish\":true,"
                        + "\"finalOutput\":\"done\",\"reason\":\"completed\"}",
                10, 5, "stub-model")));
        RecordingListener trace = new RecordingListener();
        StructuredDecisionEngine engine = engine(model, trace);

        AgentDecision decision = engine.decide(context());

        assertThat(decision.finish()).isTrue();
        AgentTraceEvent succeeded = trace.events.stream()
                .filter(event -> event.status() == AgentStepResult.Status.SUCCEEDED).findFirst()
                .orElseThrow();
        assertThat(succeeded.metadata()).doesNotContainKey("rawOutputPreview")
                .containsEntry("modelName", "stub-model");
    }

    /** 装配真实决策器与桩客户端。 */
    private StructuredDecisionEngine engine(StubChatModel model, RecordingListener trace) {
        return new StructuredDecisionEngine(
                ChatClient.builder(model).build(),
                new AgentTracePublisher(List.of(trace)),
                new ObjectMapper(),
                new ScenarioCompletionPolicyRegistry(List.of()));
    }

    /** 测试决策上下文。 */
    private AgentDecisionContext context() {
        AgentScenarioProfile profile = new AgentScenarioProfile(
                AgentScenarioId.MAIN_CHAT, "test", Set.of("read"), Set.of(),
                4, 4, "text", "direct");
        AgentRunContext runContext = new AgentRunContext("run-diag", AgentScenarioId.MAIN_CHAT,
                "conv", "user", null, null, null, Map.of());
        AgentRunRequest request = new AgentRunRequest("goal", runContext, Map.of());
        return new AgentDecisionContext(request, profile, List.of(), 1, 0L,
                AgentDecisionContext.NOOP, "", "", "");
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
