package com.mychat.apps.papertrade.trader;

import com.mychat.apps.papertrade.trader.entity.po.PaperAiDecision;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** 动作归一：无持仓时的 hold 不是「持有」，落库前应改成 flat（空仓观望）。 */
class PaperAiDecisionActionNormalizeTest {

    /** 无持仓 + hold → flat，避免前端显示「持有」与 AI 说的「不买入」矛盾。 */
    @Test
    void shouldTurnHoldIntoFlatWithoutPosition() {
        assertThat(PaperAiTraderService.normalizeAction(PaperAiDecision.ACTION_HOLD, false))
                .isEqualTo(PaperAiDecision.ACTION_FLAT);
    }

    /** 已有持仓 + hold → 保持 hold。 */
    @Test
    void shouldKeepHoldWhenPositionExists() {
        assertThat(PaperAiTraderService.normalizeAction(PaperAiDecision.ACTION_HOLD, true))
                .isEqualTo(PaperAiDecision.ACTION_HOLD);
    }

    /** flat / buy / sell 不受影响。 */
    @Test
    void shouldLeaveOtherActionsUntouched() {
        assertThat(PaperAiTraderService.normalizeAction(PaperAiDecision.ACTION_FLAT, true))
                .isEqualTo(PaperAiDecision.ACTION_FLAT);
        assertThat(PaperAiTraderService.normalizeAction("BUY", false)).isEqualTo("BUY");
        assertThat(PaperAiTraderService.normalizeAction("SELL", false)).isEqualTo("SELL");
    }

    /** 模型的「不操作」同义词统一落成 flat，不能再出现 SKIP + UNSUPPORTED_ACTION。 */
    @Test
    void shouldMapSkipAliasesToFlat() {
        for (String alias : new String[]{"SKIP", "skip", "pass", "wait", "observe", "none"}) {
            assertThat(PaperAiTraderService.normalizeAction(alias, false)).as(alias)
                    .isEqualTo(PaperAiDecision.ACTION_FLAT);
        }
    }

    /** 未知动作与空动作按不操作处理，避免落库后被闸门判为不支持。 */
    @Test
    void shouldMapUnknownOrBlankActionToFlat() {
        assertThat(PaperAiTraderService.normalizeAction("HOLD_OR_WHATEVER", false))
                .isEqualTo(PaperAiDecision.ACTION_FLAT);
        assertThat(PaperAiTraderService.normalizeAction(null, true))
                .isEqualTo(PaperAiDecision.ACTION_FLAT);
        assertThat(PaperAiTraderService.normalizeAction("  ", true))
                .isEqualTo(PaperAiDecision.ACTION_FLAT);
    }
}
