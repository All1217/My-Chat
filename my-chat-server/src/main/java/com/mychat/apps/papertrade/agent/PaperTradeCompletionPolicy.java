package com.mychat.apps.papertrade.agent;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentStepResult;
import com.mychat.agent.api.CompletionRequest;
import com.mychat.agent.api.ScenarioCompletionPolicy;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** 交易员完成契约：必须有成功的决策动作且通过代码级输出契约；空批次合法。 */
@Component
public class PaperTradeCompletionPolicy implements ScenarioCompletionPolicy {

    /** 只负责交易员场景。 */
    @Override
    public AgentScenarioId scenarioId() {
        return AgentScenarioId.PAPER_TRADER;
    }

    /** 返回 null 允许 finish；否则返回可执行的重试原因。 */
    @Override
    public String check(CompletionRequest request) {
        AgentStepResult review = null;
        for (AgentStepResult step : request.steps()) {
            if ("paper_trade_review".equals(step.actionId())
                    && step.status() == AgentStepResult.Status.SUCCEEDED) {
                review = step;
            }
        }
        if (review == null) {
            return "finish 前必须已有成功的 paper_trade_review 动作";
        }
        Object contract = review.metadata().get("outputContract");
        if (!"PASSED".equals(String.valueOf(contract))) {
            String reason = String.valueOf(review.metadata().getOrDefault("outputContractReason", ""));
            return StringUtils.hasText(reason)
                    ? "交易批次未通过代码级输出契约: " + reason
                    : "交易批次未通过代码级输出契约";
        }
        // 空决策合法：不把「有候选但 hold」判失败，避免逼模型编造决策。
        return null;
    }
}
