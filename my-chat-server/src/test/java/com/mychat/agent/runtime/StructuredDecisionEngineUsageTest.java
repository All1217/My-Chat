package com.mychat.agent.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.trace.AgentTracePublisher;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentMatchers;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.ResponseEntity;
import org.springframework.ai.chat.client.advisor.api.Advisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** StructuredDecisionEngine 从 ChatResponse 采集 usage 的行为。 */
class StructuredDecisionEngineUsageTest {

    /** 模型返回的 usage 与 model 名应传给本次决策的 sink。 */
    @Test
    void shouldRecordUsageFromResponseMetadata() {
        Fixture fixture = new Fixture();
        fixture.stubResponse(new Usage() {
            @Override
            public Integer getPromptTokens() {
                return 12;
            }

            @Override
            public Integer getCompletionTokens() {
                return 3;
            }

            @Override
            public Object getNativeUsage() {
                return null;
            }
        }, "stub-model");
        int[] captured = new int[2];
        String[] model = {""};

        AgentDecision decision = fixture.engine.decide(context(
                (prompt, completion, name) -> {
                    captured[0] += prompt;
                    captured[1] += completion;
                    model[0] = name;
                }));

        assertThat(decision.actionId()).isEqualTo("read");
        assertThat(captured[0]).isEqualTo(12);
        assertThat(captured[1]).isEqualTo(3);
        assertThat(model[0]).isEqualTo("stub-model");
    }

    /** usage 缺失时不应抛错，按 0 记录。 */
    @Test
    void shouldRecordZeroWhenUsageMissing() {
        Fixture fixture = new Fixture();
        fixture.stubResponse(null, "stub-model");
        int[] captured = new int[2];

        fixture.engine.decide(context((prompt, completion, name) -> {
            captured[0] += prompt;
            captured[1] += completion;
        }));

        assertThat(captured[0]).isZero();
        assertThat(captured[1]).isZero();
    }

    /** 构造决策上下文。 */
    private AgentDecisionContext context(AgentUsageSink sink) {
        AgentRunContext runContext = new AgentRunContext("run", AgentScenarioId.MAIN_CHAT,
                "conversation", null, null, null, null, Map.of());
        AgentRunRequest request = new AgentRunRequest("goal", runContext, Map.of());
        AgentScenarioProfile profile = new AgentScenarioProfile(
                AgentScenarioId.MAIN_CHAT, "test", Set.of("read"), Set.of(),
                3, 3, "text", "direct");
        return new AgentDecisionContext(request, profile, List.of(), 1, 0L, sink);
    }

    /** 组装 mock 的 ChatClient 链。 */
    private static final class Fixture {

        private final StructuredDecisionEngine engine;

        /** 建立固定决策载荷与 metadata 的引擎。 */
        private Fixture() {
            ChatClient client = mock(ChatClient.class);
            ChatClient.ChatClientRequestSpec requestSpec = mock(ChatClient.ChatClientRequestSpec.class);
            ChatClient.CallResponseSpec responseSpec = mock(ChatClient.CallResponseSpec.class);
            when(client.prompt()).thenReturn(requestSpec);
            when(requestSpec.user(
                    ArgumentMatchers.<Consumer<ChatClient.PromptUserSpec>>any())).thenReturn(requestSpec);
            when(requestSpec.advisors(ArgumentMatchers.<Advisor[]>any())).thenReturn(requestSpec);
            when(requestSpec.call()).thenReturn(responseSpec);
            when(responseSpec.responseEntity(StructuredDecisionEngine.DecisionPayload.class))
                    .thenAnswer(invocation -> stubAnswer);
            this.engine = new StructuredDecisionEngine(
                    client, new AgentTracePublisher(List.of()), new ObjectMapper());
        }

        private ResponseEntity<ChatResponse, StructuredDecisionEngine.DecisionPayload> stubAnswer;

        /** 预置模型响应与 usage。 */
        private void stubResponse(Usage usage, String model) {
            ChatResponseMetadata.Builder builder = ChatResponseMetadata.builder().model(model);
            if (usage != null) {
                builder.usage(usage);
            }
            ChatResponse response = new ChatResponse(
                    List.of(new Generation(new AssistantMessage("{}"))), builder.build());
            this.stubAnswer = new ResponseEntity<>(response,
                    new StructuredDecisionEngine.DecisionPayload(
                            "read", "go", Map.of(), false, "", "reason"));
        }
    }
}
