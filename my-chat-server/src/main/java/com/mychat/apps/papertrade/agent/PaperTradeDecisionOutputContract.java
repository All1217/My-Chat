package com.mychat.apps.papertrade.agent;

import com.mychat.agent.api.ActionOutputContract;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.ContractVerdict;
import org.springframework.stereotype.Component;

/** 交易员动作输出硬契约：observation 必须是可解析的 TradeDecisionBatch（空数组合法）。 */
@Component
public class PaperTradeDecisionOutputContract implements ActionOutputContract {

    private final PaperTradeDecisionCodec codec;

    /** 注入决策编解码器。 */
    public PaperTradeDecisionOutputContract(PaperTradeDecisionCodec codec) {
        this.codec = codec;
    }

    /** 只约束交易员决策动作。 */
    @Override
    public String actionId() {
        return "paper_trade_review";
    }

    /** 解析 observation 并返回结论。 */
    @Override
    public ContractVerdict verify(AgentStepResult step) {
        if (step == null) {
            return ContractVerdict.violated("动作步骤为空");
        }
        PaperTradeDecisionCodec.Batch batch = codec.parseRaw(step.observation());
        if (batch == null) {
            return ContractVerdict.violated("observation 不是合法 TradeDecisionBatch");
        }
        return ContractVerdict.passed(batch.decisionCount());
    }
}
