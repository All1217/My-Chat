package com.mychat.apps.papertrade.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.agent.api.AgentStepResult;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** 交易员动作输出硬契约：空数组合法，散文不合法。 */
class PaperTradeDecisionOutputContractTest {

    private final PaperTradeDecisionOutputContract contract =
            new PaperTradeDecisionOutputContract(new PaperTradeDecisionCodec(new ObjectMapper()));

    /** 空数组通过且 count=0。 */
    @Test
    void shouldPassEmptyBatch() {
        AgentStepResult step = new AgentStepResult(
                1, "paper_trade_review", AgentStepResult.Status.SUCCEEDED,
                "{\"decisions\":[]}", null, Map.of());

        assertThat(contract.verify(step).passed()).isTrue();
        assertThat(contract.verify(step).decisionCount()).isZero();
    }

    /** 非批次观察不通过。 */
    @Test
    void shouldViolateProse() {
        AgentStepResult step = new AgentStepResult(
                1, "paper_trade_review", AgentStepResult.Status.SUCCEEDED,
                "OK", null, Map.of());

        assertThat(contract.verify(step).passed()).isFalse();
    }
}
