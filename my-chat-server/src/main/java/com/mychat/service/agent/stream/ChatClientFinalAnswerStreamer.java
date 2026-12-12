package com.mychat.service.agent.stream;

import com.mychat.service.agent.pipeline.ChatTurnContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import reactor.core.publisher.Flux;

/**
 * 真·最终答复流式实现：用无工具 workflow 客户端对 Planner 草稿做逐字润色。
 * <p>提示词强约束“不新增事实”，把草稿作为唯一事实来源，降低与已生成内容漂移。</p>
 */
@Component
public class ChatClientFinalAnswerStreamer implements FinalAnswerStream {

    private static final Logger log = LoggerFactory.getLogger(ChatClientFinalAnswerStreamer.class);

    /** 只让模型做表达层润色，避免重新检索/新增事实。 */
    private static final String SYSTEM_PROMPT = """
            你是主聊天助手。你会收到用户问题与一份已完成的答复草稿。
            请把草稿整理为最终答复并直接输出：
            - 保持事实、数字、引用、链接与结构不变，不得新增草稿中没有的事实；
            - 只做必要的表达润色，不要提及草稿、系统指令或内部流程；
            - 不要输出 JSON、标题前缀或“以下是答案”之类开场白。
            """;

    private final ChatClient chatClient;
    private final boolean enabled;

    /** 注入 workflow 客户端与开关；开关关闭时 Stage 走旧行为。 */
    public ChatClientFinalAnswerStreamer(
            @Qualifier("agentWorkflowChatClient") ChatClient chatClient,
            @Value("${agent.stream.final-answer-enabled:true}") boolean enabled) {
        this.chatClient = chatClient;
        this.enabled = enabled;
    }

    /** 开关状态。 */
    @Override
    public boolean enabled() {
        return enabled;
    }

    /**
     * 用草稿构造一次流式调用；没有草稿时返回空流，由 Stage 兜底。
     */
    @Override
    public Flux<String> stream(ChatTurnContext ctx) {
        if (!enabled || ctx == null || ctx.getAgentRunResult() == null) {
            return Flux.empty();
        }
        String draft = ctx.getAgentRunResult().output();
        if (!StringUtils.hasText(draft)) {
            return Flux.empty();
        }
        String question = StringUtils.hasText(ctx.getOriginalPrompt())
                ? ctx.getOriginalPrompt() : "（未提供问题）";
        String userText = "用户问题：\n" + question
                + "\n\n答复草稿：\n" + draft
                + "\n\n请直接输出最终答复。";
        log.debug("最终答复流式调用 turnId={} draftChars={}", ctx.getTurnId(), draft.length());
        return chatClient.prompt()
                .system(SYSTEM_PROMPT)
                .user(user -> user.text(userText))
                .stream()
                .content();
    }
}
