package com.mychat.agent.memory;

import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

/** 记录每次实际发送的 prompt 文本，并返回固定 finish 决策。 */
final class PromptCaptureChatModel implements ChatModel {

    private static final String FINISH = "{\"actionId\":\"\",\"instruction\":\"\","
            + "\"parameters\":{},\"finish\":true,\"finalOutput\":\"OK\",\"reason\":\"done\"}";

    private final List<String> prompts = new ArrayList<>();
    private final List<String> responses;
    private int calls;

    /** 默认第一轮就 finish。 */
    PromptCaptureChatModel() {
        this(FINISH);
    }

    /** 按顺序返回脚本响应；耗尽后重复最后一个。 */
    PromptCaptureChatModel(String... responses) {
        this.responses = responses == null || responses.length == 0
                ? List.of(FINISH) : List.of(responses);
    }

    /** 返回脚本响应，同时保存 prompt。 */
    @Override
    public ChatResponse call(Prompt prompt) {
        prompts.add(extract(prompt));
        String response = responses.get(Math.min(calls, responses.size() - 1));
        calls++;
        ChatResponseMetadata metadata = ChatResponseMetadata.builder()
                .model("capture")
                .usage(new SimpleUsage(10, 5))
                .build();
        return new ChatResponse(List.of(new Generation(new AssistantMessage(response))),
                metadata);
    }

    /** 最近一次 prompt 文本。 */
    String lastPrompt() {
        return prompts.isEmpty() ? "" : prompts.get(prompts.size() - 1);
    }

    /** 全部 prompt 文本，按调用顺序。 */
    List<String> prompts() {
        return List.copyOf(prompts);
    }

    /** 提取消息正文；兼容 Message/Content 两种 API。 */
    private static String extract(Prompt prompt) {
        StringBuilder text = new StringBuilder();
        Object instructions = prompt.getInstructions();
        if (instructions instanceof List<?> list) {
            for (Object item : list) {
                text.append(content(item)).append('\n');
            }
        }
        if (text.isEmpty()) {
            text.append(prompt);
        }
        return text.toString();
    }

    /** 单条消息取正文；失败则退回 toString。 */
    private static String content(Object item) {
        try {
            Method method = item.getClass().getMethod("getText");
            Object value = method.invoke(item);
            return value == null ? "" : String.valueOf(value);
        } catch (Exception ignored) {
            return String.valueOf(item);
        }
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
