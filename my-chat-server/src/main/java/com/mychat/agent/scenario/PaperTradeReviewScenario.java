package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import org.springframework.stereotype.Component;

import java.util.Set;

/** 模拟炒股审单员：只读工具、独立放行，不参与下单。 */
@Component
public final class PaperTradeReviewScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.PAPER_TRADE_REVIEW)
            .version("review-v1")
            .allowedActions(Set.of("paper_trade_gate"))
            .allowedTools(Set.of("paper-decision", "paper-research-feed",
                    "paper-market", "paper-strategy"))
            .maxSteps(2)
            .maxToolCalls(3)
            .outputType("trade_review_verdict")
            .answerPolicy("direct")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("ephemeral")
            .contextPolicy("explicit-rubric")
            .qualityPolicy("none")
            .systemConstraint("""
                    你是独立审单员，只读不写：不得下单、不得修改决策或研究卡片。
                    只审 action=BUY 的决策；SELL / HOLD 一律 PASS。
                    每个 BUY 必须回答三件事：证据是否存在于本轮上下文、研究卡里的 risks 是否被正面回应、
                    是否违反既定策略或仓位约束。证据不足判 REVISE；引用不存在的证据判 BLOCK。
                    """)
            .plannerGuidance("""
                    第 1 步调用动作 paper_trade_gate 完成审核；拿到结论后第 2 步 finish=true，
                    finalOutput 只放审单 JSON，不要复述决策内容。
                    """)
            .finalOutputLimit(2000)
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 审单 smoke 用例。 */
    @Override
    public String smokeCaseId() {
        return "paper-trade-review-001";
    }
}
