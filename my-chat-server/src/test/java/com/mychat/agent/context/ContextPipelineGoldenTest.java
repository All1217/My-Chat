package com.mychat.agent.context;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 上下文管线黄金用例：超预算证据、超大工具输出、极小预算、尾部结论。 */
class ContextPipelineGoldenTest {

    /** 4 字符≈1 token，避免测试依赖真实 tokenizer。 */
    private static final TokenEstimator ESTIMATOR = text ->
            text == null || text.isEmpty() ? 0 : Math.max(1, text.length() / 4);

    private final ContextAllocator allocator = new ContextAllocator(new ContextCompressor());

    /** 4101 字证据在 1000 token 预算内被压缩，但尾部结论必须保留。 */
    @Test
    void shouldKeepTailConclusionWhenEvidenceOverBudget() {
        String evidence = "过程数据".repeat(820) + "最终结论：选方案 B。";
        List<ContextItem> items = List.of(
                ContextItem.of("goal", ContextItem.Kind.GOAL, 100, "回答用户问题"),
                ContextItem.of("evidence", ContextItem.Kind.EVIDENCE, 90, evidence));

        ContextAllocator.Allocation allocation = allocator.allocate(items, budget(1_000), ESTIMATOR);

        assertThat(allocation.usedTokens()).isLessThanOrEqualTo(1_000);
        assertThat(allocation.retained()).anySatisfy(item -> {
            if (item.id().equals("evidence")) {
                assertThat(item.content()).contains("最终结论").contains("已压缩");
            }
        });
        assertThat(allocation.compressed()).isPositive();
    }

    /** 6 万字工具输出压缩后仍不超预算，且保留尾部。 */
    @Test
    void shouldCompressHugeToolOutput() {
        String huge = "x".repeat(60_000) + "TAIL-MARK";
        List<ContextItem> items = List.of(
                ContextItem.of("tool", ContextItem.Kind.EVIDENCE, 90, huge));

        ContextAllocator.Allocation allocation = allocator.allocate(items, budget(2_000), ESTIMATOR);

        assertThat(allocation.usedTokens()).isLessThanOrEqualTo(2_000);
        assertThat(allocation.retained()).isNotEmpty();
        assertThat(allocation.retained().get(0).content()).contains("TAIL-MARK");
    }

    /** 极小预算：pinned 目标优先保留，证据被丢弃并计数。 */
    @Test
    void shouldKeepPinnedGoalUnderTinyBudget() {
        List<ContextItem> items = List.of(
                ContextItem.of("goal", ContextItem.Kind.GOAL, 100, "目标：必须保留我"),
                ContextItem.of("e1", ContextItem.Kind.EVIDENCE, 90, "x".repeat(10_000)),
                ContextItem.of("e2", ContextItem.Kind.EVIDENCE, 89, "y".repeat(10_000)),
                ContextItem.of("e3", ContextItem.Kind.EVIDENCE, 88, "z".repeat(10_000)));

        ContextAllocator.Allocation allocation = allocator.allocate(items, budget(200), ESTIMATOR);

        assertThat(allocation.retained()).anyMatch(item -> item.id().equals("goal"));
        assertThat(allocation.dropped()).isPositive();
        assertThat(allocation.usedTokens()).isLessThanOrEqualTo(200);
    }

    /** 渲染带类型标头与引用。 */
    @Test
    void shouldRenderTypeHeaderAndRef() {
        ContextItem item = new ContextItem("e1", ContextItem.Kind.EVIDENCE,
                ContextBlock.Role.USER, "search", 90, 10, "内容", "art:s1",
                ContextItem.Trust.DIRECT, 1);
        String text = new ContextRenderer().render(List.of(item));
        assertThat(text).contains("EVIDENCE").contains("内容").contains("art:s1");
    }

    /** 构造指定输入预算的 TokenBudget（reserve/margin 固定）。 */
    private static TokenBudget budget(int inputTokens) {
        return new TokenBudget(inputTokens + 100 + 50, 100, 50, Map.of());
    }
}
