package com.mychat.agent.context;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ContextAllocator 的优先级、压缩、丢弃与空输入。 */
class ContextAllocatorTest {

    /** 测试用近似估算：每 4 个字符 1 token。 */
    private static final TokenEstimator ESTIMATOR =
            text -> text == null || text.isEmpty() ? 0 : (text.length() + 3) / 4;

    private final ContextAllocator allocator = new ContextAllocator(new ContextCompressor());

    /** 1000 输入预算：pinned 150 / must 550 / nice 300。 */
    private static TokenBudget budget() {
        return new TokenBudget(1_000, 0, 0, Map.of());
    }

    /** 高优先级先占配额；同 tier 放不下的直接丢弃。 */
    @Test
    void highPriorityIsRetainedFirst() {
        List<ContextItem> items = List.of(
                item("goal", ContextItem.Kind.GOAL, 100, 150, "目标"),
                item("constraint", ContextItem.Kind.CONSTRAINT, 90, 150, "约束"),
                item("evidence", ContextItem.Kind.EVIDENCE, 50, 100, "证据"));

        ContextAllocator.Allocation result = allocator.allocate(items, budget(), ESTIMATOR);

        assertEquals(2, result.retained().size());
        assertEquals("goal", result.retained().get(0).id());
        assertEquals("evidence", result.retained().get(1).id());
        assertEquals(1, result.dropped());
        assertEquals(250, result.usedTokens());
        assertTrue(result.report().contains(TokenBudget.TIER_PINNED + "=150/150"));
    }

    /** 单条超出配额时压缩保尾部，且 retained 总 token 不超预算。 */
    @Test
    void oversizedItemIsCompressedToFitBudget() {
        String content = "头部细节".repeat(1_000) + "最终结论";
        ContextItem evidence = ContextItem.of("evidence", ContextItem.Kind.EVIDENCE, 50, content);

        ContextAllocator.Allocation result = allocator.allocate(List.of(evidence), budget(), ESTIMATOR);

        assertEquals(1, result.retained().size());
        assertEquals(1, result.compressed());
        assertEquals(0, result.dropped());
        assertTrue(result.usedTokens() <= budget().inputBudget());
        assertTrue(result.usedTokens() <= budget().tierTokens(TokenBudget.TIER_MUST));
        assertEquals(result.usedTokens(),
                result.retained().stream().mapToInt(ContextItem::tokens).sum());
        assertTrue(result.retained().get(0).content().contains("已压缩"));
        assertTrue(result.retained().get(0).content().contains("最终结论"));
    }

    /** 空输入返回空结果与可读报告。 */
    @Test
    void emptyInputReturnsEmptyAllocation() {
        ContextAllocator.Allocation result = allocator.allocate(List.of(), budget(), ESTIMATOR);

        assertTrue(result.retained().isEmpty());
        assertEquals(0, result.usedTokens());
        assertEquals(0, result.dropped());
        assertEquals(0, result.compressed());
        assertFalse(result.report().isBlank());
        assertTrue(allocator.allocate(null, budget(), ESTIMATOR).retained().isEmpty());
    }

    /** 建立带显式 token 数的测试条目。 */
    private static ContextItem item(String id, ContextItem.Kind kind, int priority, int tokens, String content) {
        return ContextItem.of(
                id, kind, ContextBlock.Role.USER, "test", priority, tokens, content,
                null, ContextItem.Trust.DIRECT, 0);
    }
}
