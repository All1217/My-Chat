package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.runtime.AnswerPolicy;
import com.mychat.agent.runtime.ObservationAnswerPolicy;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/** 交易评估员：只读复盘 + 阶段评估 JSON。 */
@Component
public final class PaperTradeEvaluatorScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.PAPER_TRADE_EVALUATOR)
            .version("phase5-v1")
            .allowedActions(Set.of("paper_trade_evaluate", "general", "recall"))
            .allowedTools(Set.of("paper-strategy", "paper-decision", "paper-run", "paper-note",
                    "paper-market", "paper-research-feed", "mcp-crawler", "web-search"))
            .maxSteps(6)
            .maxToolCalls(10)
            .outputType("stage_eval_batch")
            .answerPolicy("paper-trade-evaluator")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("ephemeral")
            .contextPolicy("paper-trade-evaluator")
            .qualityPolicy("none")
            .systemConstraint("只读复盘并输出阶段叙述与可编辑策略建议；禁止下单、禁止改锁定风控/value_tier。")
            .plannerGuidance("""
                    【PAPER 强制规则】
                    1. 必须先调用动作 paper_trade_evaluate；批次 JSON / 等级变更只能出现在该动作 observation 或写工具中。
                    2. 动作成功后 finish=true，finalOutput 只写短确认（如 OK），不超过 200 字。
                    3. 严禁把 ResearchCardBatch / TradeDecisionBatch / StageEvalBatch 写入 finalOutput。
                    """)
            .finalOutputLimit(200)
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 评估员 smoke 用例。 */
    @Override
    public String smokeCaseId() {
        return "paper-evaluator-smoke-001";
    }

    /** 具名答复策略。 */
    @Override
    public Optional<AnswerPolicy> additionalAnswerPolicy() {
        return Optional.of(new ObservationAnswerPolicy("paper-trade-evaluator"));
    }
}
