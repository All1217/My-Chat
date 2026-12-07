package com.mychat.agent.eval;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.runtime.AgentRuntimeConfiguration;

import java.util.List;

/** 测试侧的真实场景 Profile 入口；plan2 改为从声明读取。 */
public final class RealScenarioProfiles {

    private static final AgentRuntimeConfiguration CONFIGURATION = new AgentRuntimeConfiguration();

    /** 工具类不实例化。 */
    private RealScenarioProfiles() {
    }

    /** 按枚举取真实 Profile；未覆盖的枚举直接失败，避免静默新增场景。 */
    public static AgentScenarioProfile of(AgentScenarioId scenarioId) {
        return switch (scenarioId) {
            case MAIN_CHAT -> CONFIGURATION.mainChatRuntimeProfile();
            case ROLEPLAY -> CONFIGURATION.roleplayRuntimeProfile();
            case MARKET_ANALYSIS -> CONFIGURATION.marketAnalysisRuntimeProfile();
            case INTERVIEWER -> CONFIGURATION.interviewerRuntimeProfile();
            case PAPER_RESEARCH -> CONFIGURATION.paperResearchRuntimeProfile();
            case PAPER_TRADER -> CONFIGURATION.paperTraderRuntimeProfile();
            case PAPER_WAREHOUSE_ANALYST ->
                    CONFIGURATION.paperWarehouseAnalystRuntimeProfile();
            case PAPER_TRADE_EVALUATOR -> CONFIGURATION.paperTradeEvaluatorRuntimeProfile();
        };
    }

    /** 8 个正式场景。 */
    public static List<AgentScenarioProfile> all() {
        return List.of(
                of(AgentScenarioId.MAIN_CHAT),
                of(AgentScenarioId.ROLEPLAY),
                of(AgentScenarioId.MARKET_ANALYSIS),
                of(AgentScenarioId.INTERVIEWER),
                of(AgentScenarioId.PAPER_RESEARCH),
                of(AgentScenarioId.PAPER_TRADER),
                of(AgentScenarioId.PAPER_WAREHOUSE_ANALYST),
                of(AgentScenarioId.PAPER_TRADE_EVALUATOR));
    }
}
