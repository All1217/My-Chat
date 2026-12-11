package com.mychat.agent.context;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 长任务形状回归：20 组「证据长度 × token 预算」不变量 + 内容去重。 */
class ContextLongTaskTwentyCaseTest {

    /** 4 字符≈1 token。 */
    private static final TokenEstimator ESTIMATOR = text ->
            text == null || text.isEmpty() ? 0 : Math.max(1, text.length() / 4);

    private final ContextAllocator allocator = new ContextAllocator(new ContextCompressor());

    /** 20 组长任务形状：绝不超预算；保留则保尾部，丢弃则有计数。 */
    @Test
    void shouldHoldInvariantsAcrossTwentyLongTaskShapes() {
        int[][] shapes = {
                {500, 200}, {1_000, 200}, {2_000, 300}, {4_000, 500}, {8_000, 1_000},
                {12_000, 1_500}, {20_000, 2_000}, {40_000, 3_000}, {60_000, 4_000},
                {100_000, 5_000}, {3_000, 1_000}, {1_500, 400}, {2_500, 600},
                {5_000, 800}, {10_000, 1_200}, {16_000, 1_800}, {24_000, 2_200},
                {32_000, 2_600}, {48_000, 3_200}, {80_000, 4_500},
        };
        for (int index = 0; index < shapes.length; index++) {
            int chars = shapes[index][0];
            int inputBudget = shapes[index][1];
            String tail = "TAIL-" + index;
            String evidence = "x".repeat(chars) + tail;
            List<ContextItem> items = List.of(
                    ContextItem.of("goal", ContextItem.Kind.GOAL, 100, "回答用户问题"),
                    ContextItem.of("evidence", ContextItem.Kind.EVIDENCE, 90, evidence));
            TokenBudget budget = new TokenBudget(inputBudget + 100 + 50, 100, 50, Map.of());

            ContextAllocator.Allocation allocation = allocator.allocate(items, budget, ESTIMATOR);

            assertThat(allocation.usedTokens())
                    .as("shape %d 超预算", index)
                    .isLessThanOrEqualTo(inputBudget);
            boolean evidenceKept = allocation.retained().stream()
                    .anyMatch(item -> item.id().equals("evidence"));
            if (evidenceKept) {
                String kept = allocation.retained().stream()
                        .filter(item -> item.id().equals("evidence"))
                        .map(ContextItem::content).findFirst().orElse("");
                assertThat(kept).as("shape %d 丢尾部", index).contains(tail);
            } else {
                assertThat(allocation.dropped()).as("shape %d 未计数丢弃", index).isPositive();
            }
        }
    }

    /** 相同内容只保留一份，避免同一证据占两次预算。 */
    @Test
    void shouldDeduplicateIdenticalEvidence() {
        String same = "y".repeat(1_000) + "TAIL";
        List<ContextItem> items = new ArrayList<>();
        items.add(ContextItem.of("goal", ContextItem.Kind.GOAL, 100, "目标"));
        items.add(ContextItem.of("e1", ContextItem.Kind.EVIDENCE, 90, same));
        items.add(ContextItem.of("e2", ContextItem.Kind.EVIDENCE, 80, same));

        ContextAllocator.Allocation allocation = allocator.allocate(
                items, new TokenBudget(4_000, 100, 50, Map.of()), ESTIMATOR);

        assertThat(allocation.retained()).anyMatch(item -> item.id().equals("e1"));
        assertThat(allocation.retained()).noneMatch(item -> item.id().equals("e2"));
        assertThat(allocation.dropped()).isPositive();
    }
}
