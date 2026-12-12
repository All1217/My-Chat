package com.mychat.service.agent.context;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 上下文用量：百分比、供应商校准与压缩更新。 */
class ChatContextUsageTest {

    /** 估算快照输出百分比与四类分解。 */
    @Test
    void shouldBuildPercentAndBreakdown() {
        Map<String, Integer> breakdown = new LinkedHashMap<>();
        breakdown.put(ChatContextUsage.SYSTEM, 4_300);
        breakdown.put(ChatContextUsage.DIALOGUE, 18_200);
        breakdown.put(ChatContextUsage.TOOL_RESULTS, 200);
        breakdown.put(ChatContextUsage.OTHER, 100);

        ChatContextUsage usage = ChatContextUsage.estimated(22_800, 32_000, breakdown);

        assertThat(usage.percent()).isEqualTo(71);
        assertThat(usage.breakdown()).containsEntry(ChatContextUsage.DIALOGUE, 18_200);
        assertThat(usage.breakdown().values().stream().mapToInt(Integer::intValue).sum())
                .isEqualTo(22_800);
    }

    /** 供应商总量校准：差额计入“其他”，拆分之和等于总量。 */
    @Test
    void shouldCalibrateWithProviderTotal() {
        Map<String, Integer> breakdown = new LinkedHashMap<>();
        breakdown.put(ChatContextUsage.SYSTEM, 1_000);
        breakdown.put(ChatContextUsage.DIALOGUE, 2_000);
        breakdown.put(ChatContextUsage.OTHER, 0);

        ChatContextUsage usage = ChatContextUsage.estimated(3_000, 32_000, breakdown)
                .withProviderTotal(5_000);

        assertThat(usage.totalTokens()).isEqualTo(5_000);
        assertThat(usage.source()).isEqualTo("provider");
        assertThat(usage.breakdown().get(ChatContextUsage.OTHER)).isEqualTo(2_000);
        assertThat(usage.breakdown().values().stream().mapToInt(Integer::intValue).sum())
                .isEqualTo(5_000);
    }

    /** 供应商总量小于估算拆分时按比例收敛，保证拆分之和等于总量。 */
    @Test
    void shouldShrinkBreakdownWhenProviderTotalIsSmaller() {
        Map<String, Integer> breakdown = new LinkedHashMap<>();
        breakdown.put(ChatContextUsage.SYSTEM, 136);
        breakdown.put(ChatContextUsage.DIALOGUE, 11_548);

        ChatContextUsage usage = ChatContextUsage.estimated(11_684, 32_000, breakdown)
                .withProviderTotal(8_747);

        assertThat(usage.totalTokens()).isEqualTo(8_747);
        assertThat(usage.breakdown().values().stream().mapToInt(Integer::intValue).sum())
                .isEqualTo(8_747);
        assertThat(usage.breakdown().get(ChatContextUsage.DIALOGUE)).isLessThan(11_548);
    }

    /** 压缩后更新总量、节省量与撤销状态。 */
    @Test
    void shouldUpdateAfterCompaction() {
        Map<String, Integer> breakdown = new LinkedHashMap<>();
        breakdown.put(ChatContextUsage.DIALOGUE, 8_000);

        ChatContextUsage usage = ChatContextUsage.estimated(8_000, 32_000, breakdown)
                .withCompaction(5_000, 3_000, true);

        assertThat(usage.totalTokens()).isEqualTo(5_000);
        assertThat(usage.tokensSaved()).isEqualTo(3_000);
        assertThat(usage.canUndo()).isTrue();
        assertThat(usage.percent()).isEqualTo(16);
    }
}
