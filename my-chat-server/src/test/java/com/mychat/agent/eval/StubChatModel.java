package com.mychat.agent.eval;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/** 按脚本顺序返回 ChatResponse 的离线模型，不连任何模型端点。 */
public final class StubChatModel implements ChatModel {

    private final Deque<ScriptedTurn> turns;
    private int calls;

    /** 用预置轮次构建桩模型。 */
    public StubChatModel(List<ScriptedTurn> turns) {
        this.turns = new ArrayDeque<>(turns == null ? List.of() : turns);
    }

    /** 返回下一轮脚本响应；脚本耗尽视为用例错误。 */
    @Override
    public ChatResponse call(Prompt prompt) {
        ScriptedTurn turn = turns.pollFirst();
        if (turn == null) {
            throw new IllegalStateException(
                    "StubChatModel 没有可用响应，已调用 " + calls + " 次");
        }
        calls++;
        Usage usage = new SimpleUsage(turn.promptTokens(), turn.completionTokens());
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .model(turn.model())
                .usage(usage)
                .build();
        return new ChatResponse(
                List.of(new Generation(new AssistantMessage(turn.json()))), metadata);
    }

    /** 已消费的模型调用次数。 */
    public int callCount() {
        return calls;
    }

    /** 一轮脚本：响应 JSON + usage。 */
    public record ScriptedTurn(String json, int promptTokens, int completionTokens, String model) {
    }

    /** 最小 Usage 实现。 */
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

        /** 原始 usage 不提供。 */
        @Override
        public Object getNativeUsage() {
            return null;
        }
    }
}
