package com.mychat.agent.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.trace.AgentTracePublisher;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 决策器提示必须写清 recall 的 handle/offset 语义，避免模型猜 offset 越界或反复回读。 */
class StructuredDecisionEngineRecallGuidanceTest {

    /** 开放 recall 的场景：提示里必须给出 handle、默认 offset、8000 字上限与读完提示。 */
    @Test
    void shouldExplainRecallOffsetInPlannerPrompt() {
        CaptureChatModel model = new CaptureChatModel();
        StructuredDecisionEngine engine = engine(model);

        AgentDecision decision = engine.decide(context(profile(Set.of("general", "recall"))));

        assertThat(decision.finish()).isTrue();
        assertThat(model.lastPrompt())
                .contains("recall")
                .contains("handle")
                .contains("offset")
                .contains("默认 0")
                .contains("8000")
                .contains("已返回全文");
    }

    /** 未开放 recall 的场景：不注入回读说明，避免把未注册动作写进提示。 */
    @Test
    void shouldSkipRecallGuidanceWhenActionNotAllowed() {
        CaptureChatModel model = new CaptureChatModel();
        StructuredDecisionEngine engine = engine(model);

        engine.decide(context(profile(Set.of("general"))));

        assertThat(model.lastPrompt())
                .contains("可用动作")
                .doesNotContain("回读动作 recall")
                .doesNotContain("后续用 offset=");
    }

    /** 构造决策器：无运行工作记忆时走 legacy 提示。 */
    private static StructuredDecisionEngine engine(ChatModel model) {
        return new StructuredDecisionEngine(ChatClient.builder(model).build(),
                new AgentTracePublisher(List.of()), new ObjectMapper());
    }

    /** 固定场景 Profile。 */
    private static AgentScenarioProfile profile(Set<String> actions) {
        return new AgentScenarioProfile(AgentScenarioId.MAIN_CHAT, "test", actions, Set.of(),
                3, 3, "text", "direct");
    }

    /** 首步决策上下文。 */
    private static AgentDecisionContext context(AgentScenarioProfile profile) {
        AgentRunContext runContext = new AgentRunContext("run-recall", profile.scenarioId(),
                "conv", null, null, null, null, Map.of());
        AgentRunRequest request = new AgentRunRequest("回读测试", runContext, Map.of());
        return new AgentDecisionContext(request, profile, List.of(), 1, 0L);
    }

    /** 记录实际发送的 prompt，并返回一次合法 finish 决策。 */
    private static final class CaptureChatModel implements ChatModel {

        private static final String FINISH = "{\"actionId\":\"\",\"instruction\":\"\","
                + "\"parameters\":{},\"finish\":true,\"finalOutput\":\"OK\",\"reason\":\"done\"}";

        private String lastPrompt = "";

        /** 返回固定 finish 载荷，同时保存渲染后的 prompt。 */
        @Override
        public ChatResponse call(Prompt prompt) {
            lastPrompt = prompt.getContents();
            ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                    .model("capture")
                    .usage(new SimpleUsage(10, 5))
                    .build();
            return new ChatResponse(List.of(new Generation(new AssistantMessage(FINISH))),
                    metadata);
        }

        /** 最近一次渲染后的 prompt 文本。 */
        private String lastPrompt() {
            return lastPrompt;
        }

        /** 最小 Usage。 */
        private record SimpleUsage(int promptTokens, int completionTokens) implements Usage {

            /** 输入 token。 */
            @Override
            public Integer getPromptTokens() {
                return promptTokens;
            }

            /** 输出 token。 */
            @Override
            public Integer getCompletionTokens() {
                return completionTokens;
            }

            /** 不提供原生 usage。 */
            @Override
            public Object getNativeUsage() {
                return null;
            }
        }
    }
}
