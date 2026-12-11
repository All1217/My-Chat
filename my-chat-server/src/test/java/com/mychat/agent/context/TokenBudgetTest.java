package com.mychat.agent.context;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** TokenBudget 的输入预算、tier 配额与参数校验。 */
class TokenBudgetTest {

    /** 默认预算：32k 窗口减去 4k 输出与 512 余量。 */
    @Test
    void defaultBudgetSplitsInputByRatio() {
        TokenBudget budget = TokenBudget.defaults();

        assertEquals(27_392, budget.inputBudget());
        assertEquals(4_108, budget.tierTokens(TokenBudget.TIER_PINNED));
        assertEquals(15_065, budget.tierTokens(TokenBudget.TIER_MUST));
        assertEquals(8_217, budget.tierTokens(TokenBudget.TIER_NICE));
        assertEquals(0, budget.tierTokens("unknown"));
    }

    /** 显式比例覆盖默认比例。 */
    @Test
    void customRatiosOverrideDefaults() {
        TokenBudget budget = new TokenBudget(1_000, 0, 0,
                Map.of("pinned", 0.50, "must", 0.30, "nice", 0.20));

        assertEquals(1_000, budget.inputBudget());
        assertEquals(500, budget.tierTokens("pinned"));
        assertEquals(300, budget.tierTokens("must"));
        assertEquals(200, budget.tierTokens("nice"));
    }

    /** 非法窗口、余量与比例在构造期失败；预算不足在计算期失败。 */
    @Test
    void rejectsIllegalArguments() {
        assertThrows(IllegalArgumentException.class, () -> new TokenBudget(0, 0, 0, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new TokenBudget(1_000, -1, 0, Map.of()));
        assertThrows(IllegalArgumentException.class, () -> new TokenBudget(1_000, 0, -1, Map.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new TokenBudget(1_000, 0, 0, Map.of("pinned", 1.5)));
        assertThrows(IllegalArgumentException.class,
                () -> new TokenBudget(1_000, 0, 0, Map.of("pinned", 0.0)));

        TokenBudget tooSmall = new TokenBudget(100, 200, 0, Map.of());
        assertThrows(IllegalArgumentException.class, tooSmall::inputBudget);
    }
}
