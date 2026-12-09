package com.mychat.agent.memory;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 影子账本派生预算：p50×0.6 + 上下限 + 样本门槛。 */
class MemoryBudgetDeriverTest {

    /** 5 个样本取 p50×0.6。 */
    @Test
    void shouldDeriveFromP50() {
        Map<String, Integer> derived = MemoryBudgetDeriver.derive(Map.of(
                "PAPER_RESEARCH", List.of(5000, 6000, 7000, 8000, 9000)));

        assertThat(derived).containsEntry("PAPER_RESEARCH", 4_200);
    }

    /** 样本不足不派生。 */
    @Test
    void shouldSkipSmallSamples() {
        assertThat(MemoryBudgetDeriver.derive(Map.of(
                "PAPER_RESEARCH", List.of(5000, 6000)))).isEmpty();
    }

    /** 结果被夹在 1200–8000。 */
    @Test
    void shouldClampBudget() {
        assertThat(MemoryBudgetDeriver.derive(Map.of(
                "A", List.of(100, 100, 100, 100, 100),
                "B", List.of(100_000, 100_000, 100_000, 100_000, 100_000))))
                .containsEntry("A", 1_200)
                .containsEntry("B", 8_000);
    }
}
