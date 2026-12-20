package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentMetaPolicy;
import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.runtime.AnswerPolicy;
import com.mychat.agent.runtime.PaperBatchAnswerPolicy;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/** 模拟炒股交易员：只读上下文 + 决策落库写工具，下单由 Java 统一执行。 */
@Component
public final class PaperTraderScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.PAPER_TRADER)
            .version("phase5-v1")
            .allowedActions(Set.of("paper_trade_review", "general", "recall"))
            .allowedTools(Set.of("paper-decision", "paper-decision-write",
                    "paper-run", "paper-market", "paper-strategy"))
            .maxSteps(5)
            .maxToolCalls(8)
            .outputType("trade_decision_batch")
            .answerPolicy("paper-trader")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("ephemeral")
            .contextPolicy("paper-trader")
            .qualityPolicy("score-review")
            .systemConstraint("生成决策后只调 recordAiDecisions 落库，下单由系统在审单后统一执行；规则卖出走平台。")
            .plannerGuidance("""
                    【PAPER 强制规则】
                    1. 必须先调用动作 paper_trade_review；批次 JSON / 等级变更只能出现在该动作 observation 或写工具中。
                    2. 动作成功后 finish=true，finalOutput 只写短确认（如 OK），不超过 200 字。
                    3. 严禁把 ResearchCardBatch / TradeDecisionBatch / StageEvalBatch 写入 finalOutput。
                    """)
            .finalOutputLimit(200)
            .meta(AgentMetaPolicy.builder()
                    .mode(AgentMetaPolicy.Mode.ACTIVE)
                    .budgetPolicy(AgentMetaPolicy.BudgetPolicy.ADAPTIVE)
                    .ceilingSteps(8)
                    .maxMetaCalls(3)
                    .stopAuthority(AgentMetaPolicy.StopAuthority.MODEL_FIRST)
                    .reflectionPolicy(AgentMetaPolicy.ReflectionPolicy.PRE_DELIVERY)
                    .reflectionVetoLimit(1)
                    .evidenceContract(AgentMetaPolicy.EvidenceContract.CLAIM_CITED)
                    .reviewerScenario(AgentScenarioId.PAPER_TRADE_REVIEW.name())
                    .build())
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 交易员 smoke 用例。 */
    @Override
    public String smokeCaseId() {
        return "paper-trader-empty-001";
    }

    /** 批量观察答复策略。 */
    @Override
    public Optional<AnswerPolicy> additionalAnswerPolicy() {
        return Optional.of(new PaperBatchAnswerPolicy("paper-trader",
                Set.of("paper_trade_review")));
    }
}
