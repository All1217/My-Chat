package com.mychat.agent.context;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** LegacyContextAdapter 的 slot 前缀到 kind 映射与空块过滤。 */
class LegacyContextAdapterTest {

    /** 测试用估算：一个字符一个 token。 */
    private static final TokenEstimator ESTIMATOR = text -> text == null ? 0 : text.length();

    private final LegacyContextAdapter adapter = new LegacyContextAdapter();

    /** system.* → CONSTRAINT，memory.* → DIALOGUE，其余 → EVIDENCE。 */
    @Test
    void mapsSlotsToKinds() {
        List<ContextItem> items = adapter.fromBlocks(List.of(
                block("system.prompt", 100, "系统约束"),
                block("memory.recent", 80, "最近对话"),
                block("tool.observations", 60, "工具结果"),
                block("upload.turn", 90, "用户上传")), ESTIMATOR);

        assertEquals(4, items.size());
        assertEquals(ContextItem.Kind.CONSTRAINT, items.get(0).kind());
        assertEquals(ContextItem.Kind.DIALOGUE, items.get(1).kind());
        assertEquals(ContextItem.Kind.EVIDENCE, items.get(2).kind());
        assertEquals(ContextItem.Kind.EVIDENCE, items.get(3).kind());
        assertEquals("system.prompt", items.get(0).source());
        assertEquals("system.prompt", items.get(0).ref());
        assertEquals(4, items.get(0).tokens());
        assertEquals(0, items.get(0).stepIndex());
        assertEquals(3, items.get(3).stepIndex());
        assertEquals(ContextBlock.Role.USER, items.get(0).role());
    }

    /** 空内容块被跳过，不占索引。 */
    @Test
    void skipsBlankBlocks() {
        List<ContextItem> items = adapter.fromBlocks(List.of(
                block("system.prompt", 100, "系统约束"),
                block("tool.empty", 10, "   ")), ESTIMATOR);

        assertEquals(1, items.size());
        assertEquals("system.prompt#0", items.get(0).id());
    }

    /** 单块显式转换保留 tokens 与 index。 */
    @Test
    void convertsSingleBlock() {
        ContextItem item = adapter.fromBlock(block("system.prompt", 100, "系统约束"), 42, 7);

        assertEquals("system.prompt#7", item.id());
        assertEquals(42, item.tokens());
        assertEquals(7, item.stepIndex());
        assertEquals(ContextItem.Trust.DIRECT, item.trust());
    }

    /** 建立测试块。 */
    private static ContextBlock block(String slot, int priority, String content) {
        return new ContextBlock(
                slot, ContextBlock.Role.USER, ContextBlock.Source.READ_ONLY, priority, 1_000, content);
    }
}
