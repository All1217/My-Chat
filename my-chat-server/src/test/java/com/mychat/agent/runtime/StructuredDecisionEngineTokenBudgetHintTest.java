package com.mychat.agent.runtime;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** token 级低预算提示：≥80% 才提示收尾。 */
class StructuredDecisionEngineTokenBudgetHintTest {

    /** 未达 80% 不提示。 */
    @Test
    void shouldStaySilentBelowThreshold() {
        assertThat(StructuredDecisionEngine.tokenBudgetHint(15_000, 24_000)).isEmpty();
        assertThat(StructuredDecisionEngine.tokenBudgetHint(0, 24_000)).isEmpty();
        assertThat(StructuredDecisionEngine.tokenBudgetHint(1_000, 0)).isEmpty();
    }

    /** 达到 80% 提示收尾并带百分比。 */
    @Test
    void shouldWarnAtEightyPercent() {
        assertThat(StructuredDecisionEngine.tokenBudgetHint(19_200, 24_000))
                .contains("已用 80%").contains("finish");
    }

    /** 超过预算也提示，不抛异常。 */
    @Test
    void shouldWarnWhenOverBudget() {
        assertThat(StructuredDecisionEngine.tokenBudgetHint(30_000, 24_000))
                .contains("已用 125%");
    }
}
