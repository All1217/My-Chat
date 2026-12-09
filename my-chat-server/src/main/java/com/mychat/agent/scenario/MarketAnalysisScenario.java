package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.runtime.AnswerPolicy;
import com.mychat.agent.runtime.ObservationAnswerPolicy;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/** 市场分析场景：独立网页研究能力与显式 rubric 质量环。 */
@Component
public final class MarketAnalysisScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.MARKET_ANALYSIS)
            .version("phase5-v1")
            .allowedActions(Set.of("market_research", "general", "recall"))
            .allowedTools(Set.of("web-search"))
            .maxSteps(6)
            .maxToolCalls(6)
            .outputType("market_analysis")
            .answerPolicy("market-evidence")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("ephemeral")
            .contextPolicy("market-analysis")
            .qualityPolicy("explicit-rubric")
            .systemConstraint("并行收集市场证据；结论必须引用观察，缺少证据时明确说明。")
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 市场分析 smoke 用例。 */
    @Override
    public String smokeCaseId() {
        return "market-analysis-smoke-001";
    }

    /** 具名答复策略。 */
    @Override
    public Optional<AnswerPolicy> additionalAnswerPolicy() {
        return Optional.of(new ObservationAnswerPolicy("market-evidence"));
    }
}
