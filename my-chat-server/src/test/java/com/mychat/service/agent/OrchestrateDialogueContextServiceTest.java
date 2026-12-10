package com.mychat.service.agent;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.MessageType;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OrchestrateDialogueContextServiceTest {

    @Test
    void formatContextWithoutSummaryShowsPlaceholder() {
        OrchestrateDialogueContextService.Line u = line(MessageType.USER, "你好");
        OrchestrateDialogueContextService.Line a = line(MessageType.ASSISTANT, "你好，有什么可以帮你？");
        String ctx = OrchestrateDialogueContextService.formatContext("", List.of(u, a));
        assertTrue(ctx.contains("【会话摘要｜较早轮次压缩，可能有损】"));
        assertTrue(ctx.contains("（无）"));
        assertTrue(ctx.contains("【近期对话原文】"));
        assertTrue(ctx.contains("用户：你好"));
        assertTrue(ctx.contains("助手：你好，有什么可以帮你？"));
    }

    @Test
    void formatContextWithSummaryAndRecent() {
        String summary = "用户约定工作区为 D:/demo；曾讨论 README 结构。";
        OrchestrateDialogueContextService.Line u = line(MessageType.USER, "刚才那个文件改好了吗");
        String ctx = OrchestrateDialogueContextService.formatContext(summary, List.of(u));
        assertTrue(ctx.contains(summary));
        assertTrue(ctx.contains("用户：刚才那个文件改好了吗"));
        assertFalse(ctx.contains("【会话摘要｜较早轮次压缩，可能有损】\n（无）"));
    }

    @Test
    void formatRecentTruncatesLongMessage() {
        String longText = "x".repeat(OrchestrateDialogueContextService.PER_MESSAGE_MAX_CHARS + 40);
        String recent = OrchestrateDialogueContextService.formatRecent(
                List.of(line(MessageType.USER, longText)));
        assertTrue(recent.startsWith("用户："));
        assertTrue(recent.contains("…"));
        assertTrue(recent.length() < longText.length());
    }

    private static OrchestrateDialogueContextService.Line line(MessageType type, String text) {
        return new OrchestrateDialogueContextService.Line("evt-" + text.hashCode(), type, text);
    }
}
