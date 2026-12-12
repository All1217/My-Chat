package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.runtime.AnswerPolicy;
import com.mychat.agent.runtime.ObservationAnswerPolicy;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/** 票仓分析员：深搜后更新价值等级。 */
@Component
public final class PaperWarehouseAnalystScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.PAPER_WAREHOUSE_ANALYST)
            .version("phase5-v1")
            .allowedActions(Set.of("paper_warehouse_analyze", "general", "recall"))
            .allowedTools(Set.of("paper-market", "paper-research-feed", "paper-strategy",
                    "paper-note", "web-search"))
            .maxSteps(4)
            .maxToolCalls(8)
            .outputType("text")
            .answerPolicy("paper-warehouse-analyst")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("ephemeral")
            .contextPolicy("paper-warehouse-analyst")
            .qualityPolicy("none")
            .systemConstraint("仅对观察票深搜；用 updateValueTier 调到 1/2/3；禁止改 0、禁止下单；"
                    + "updateValueTier 成功后必须 finish，禁止重复无增量深搜占步。")
            .plannerGuidance("""
                    【PAPER 强制规则】
                    1. 必须先调用动作 paper_warehouse_analyze；批次 JSON / 等级变更只能出现在该动作 observation 或写工具中。
                    2. 动作成功后 finish=true，finalOutput 只写短确认（如 OK），不超过 200 字。
                    3. 严禁把 ResearchCardBatch / TradeDecisionBatch / StageEvalBatch 写入 finalOutput。
                    4. 票仓分析：updateValueTier 成功后下一步必须 finish=true；禁止重复无增量深搜占满步数。
                    """)
            .finalOutputLimit(200)
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 票仓分析员 smoke 用例。 */
    @Override
    public String smokeCaseId() {
        return "paper-warehouse-smoke-001";
    }

    /** 具名答复策略。 */
    @Override
    public Optional<AnswerPolicy> additionalAnswerPolicy() {
        return Optional.of(new ObservationAnswerPolicy("paper-warehouse-analyst"));
    }
}
