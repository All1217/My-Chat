package com.mychat.utils;

import com.mychat.common.ChatStreamEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * 思考 Advisor：有回合上下文才发，且带上当前步骤 id。
 */
class ReasoningStreamAdvisorTest {

    @AfterEach
    void tearDown() {
        TurnStreamContext.close();
    }

    /** 上下文存在且有推理时发一条带 stepId 的 thinking_delta。 */
    @Test
    void emitsThinkingWithStepId() {
        List<ChatStreamEvent> emitted = new ArrayList<>();
        TurnStreamContext.open("turn-1", new AtomicInteger(), emitted::add, new ArrayList<>());
        TurnStreamContext.setStep("run-step-2");

        ChatClientResponse response = responseWithReasoning("先看声明。");
        CallAdvisorChain chain = mock(CallAdvisorChain.class);
        when(chain.nextCall(any())).thenReturn(response);

        new ReasoningStreamAdvisor().adviseCall(null, chain);

        assertThat(emitted).hasSize(1);
        ChatStreamEvent event = emitted.get(0);
        assertThat(event.type()).isEqualTo(ChatStreamEvent.TYPE_THINKING_DELTA);
        assertThat(event.stepId()).isEqualTo("run-step-2");
        assertThat(event.text()).isEqualTo("先看声明。");
    }

    /** 不在回合内（后台场景共用同一 ChatClient）时静默不发。 */
    @Test
    void skipsWithoutTurnContext() {
        List<ChatStreamEvent> emitted = new ArrayList<>();
        ChatClientResponse response = responseWithReasoning("后台任务的推理");
        CallAdvisorChain chain = mock(CallAdvisorChain.class);
        when(chain.nextCall(any())).thenReturn(response);

        new ReasoningStreamAdvisor().adviseCall(null, chain);

        assertThat(emitted).isEmpty();
    }

    /** 响应无推理时什么都不发。 */
    @Test
    void skipsWithoutReasoning() {
        List<ChatStreamEvent> emitted = new ArrayList<>();
        TurnStreamContext.open("turn-1", new AtomicInteger(), emitted::add, new ArrayList<>());
        CallAdvisorChain chain = mock(CallAdvisorChain.class);
        when(chain.nextCall(any())).thenReturn(ChatClientResponse.builder()
                .chatResponse(new ChatResponse(List.of(new Generation(
                        AssistantMessage.builder().content("只有正文").build()))))
                .build());

        new ReasoningStreamAdvisor().adviseCall(null, chain);

        assertThat(emitted).isEmpty();
    }

    /** 构造带推理的响应。 */
    private static ChatClientResponse responseWithReasoning(String reasoning) {
        AssistantMessage message = AssistantMessage.builder()
                .reasoning(ReasoningPart.of(reasoning))
                .content("答复")
                .build();
        return ChatClientResponse.builder()
                .chatResponse(new ChatResponse(List.of(new Generation(message))))
                .build();
    }
}
