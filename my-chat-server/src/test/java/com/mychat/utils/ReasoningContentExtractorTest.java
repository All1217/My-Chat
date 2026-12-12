package com.mychat.utils;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.part.ReasoningPart;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 思考提取：Spring AI 2.1 的 ReasoningPart 主路径、message metadata 兜底与增量折算。
 */
class ReasoningContentExtractorTest {

    /** 主路径：reasoning parts 的 text 按序拼接。 */
    @Test
    void extractsFromReasoningParts() {
        AssistantMessage message = AssistantMessage.builder()
                .reasoning(List.of(ReasoningPart.of("先看声明，"), ReasoningPart.of("再看循环条件。")))
                .content("最终答复")
                .build();
        ChatResponse response = new ChatResponse(List.of(new Generation(message)));

        assertThat(ReasoningContentExtractor.extract(response))
                .isEqualTo("先看声明，再看循环条件。");
    }

    /** text 为空时退用 summary（OpenAI Responses 只给摘要）。 */
    @Test
    void fallsBackToReasoningSummary() {
        AssistantMessage message = AssistantMessage.builder()
                .reasoning(new ReasoningPart(null, "摘要内容", null, Map.of()))
                .content("最终答复")
                .build();

        assertThat(ReasoningContentExtractor.extract(message)).isEqualTo("摘要内容");
    }

    /** 无 parts 时读 message metadata 的 reasoningContent。 */
    @Test
    void fallsBackToMessageMetadata() {
        AssistantMessage message = AssistantMessage.builder()
                .content("最终答复")
                .properties(Map.of("reasoningContent", "旧版本的推理文本"))
                .build();

        assertThat(ReasoningContentExtractor.extract(message)).isEqualTo("旧版本的推理文本");
    }

    /** 没有思考时返回 null，不能把正文当思考。 */
    @Test
    void returnsNullWhenAbsent() {
        AssistantMessage message = AssistantMessage.builder().content("只有正文").build();

        assertThat(ReasoningContentExtractor.extract(message)).isNull();
        assertThat(ReasoningContentExtractor.extract((ChatResponse) null)).isNull();
    }

    /** nextDelta 同时兼容「累计值」与「纯增量」两种供应商。 */
    @Test
    void nextDeltaHandlesBothProviderShapes() {
        AtomicReference<String> seen = new AtomicReference<>();

        // 累计值：第 2、3 次只发新增后缀
        assertThat(ReasoningContentExtractor.nextDelta(seen, "abc")).isEqualTo("abc");
        assertThat(ReasoningContentExtractor.nextDelta(seen, "abcde")).isEqualTo("de");
        // 完全相同 → 不发
        assertThat(ReasoningContentExtractor.nextDelta(seen, "abcde")).isNull();
        // 纯增量（不以旧值开头）→ 原样发
        assertThat(ReasoningContentExtractor.nextDelta(seen, "f")).isEqualTo("f");
        // 空内容 → 不发
        assertThat(ReasoningContentExtractor.nextDelta(seen, "")).isNull();
    }
}
