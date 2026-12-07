package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;

/** Planner 强制规则与 finish 输出上限的唯一解析处；字段为空时回落到旧逻辑。 */
public final class ScenarioPlanRules {

    /** PAPER 场景 finish 时 finalOutput 的旧上限。 */
    public static final int PAPER_FINAL_OUTPUT_MAX = 200;

    /** 工具类不实例化。 */
    private ScenarioPlanRules() {
    }

    /** 返回场景的 Planner 强制规则；Profile 已声明则用声明，否则回落到旧硬编码。 */
    public static String guidance(AgentScenarioProfile profile) {
        if (profile == null) {
            return "";
        }
        if (profile.plannerGuidance() != null && !profile.plannerGuidance().isBlank()) {
            return profile.plannerGuidance();
        }
        return legacyGuidance(profile.scenarioId());
    }

    /** 返回 finish 时 finalOutput 的字数上限；0 表示不限制。 */
    public static int finalOutputLimit(AgentScenarioProfile profile) {
        if (profile == null) {
            return 0;
        }
        if (profile.finalOutputLimit() > 0) {
            return profile.finalOutputLimit();
        }
        return isPaper(profile.scenarioId()) ? PAPER_FINAL_OUTPUT_MAX : 0;
    }

    /** 旧版 PAPER 规则渲染，逐字保留以锁定迁移前的 prompt。 */
    static String legacyGuidance(AgentScenarioId scenarioId) {
        if (!isPaper(scenarioId)) {
            return "";
        }
        String action = switch (scenarioId) {
            case PAPER_RESEARCH -> "paper_research";
            case PAPER_TRADER -> "paper_trade_review";
            case PAPER_TRADE_EVALUATOR -> "paper_trade_evaluate";
            default -> "paper_warehouse_analyze";
        };
        String warehouseExtra = scenarioId == AgentScenarioId.PAPER_WAREHOUSE_ANALYST
                ? """
                4. 票仓分析：updateValueTier 成功后下一步必须 finish=true；禁止重复无增量深搜占满步数。
                """
                : "";
        return """
                【PAPER 强制规则】
                1. 必须先调用动作 %s；批次 JSON / 等级变更只能出现在该动作 observation 或写工具中。
                2. 动作成功后 finish=true，finalOutput 只写短确认（如 OK），不超过 %d 字。
                3. 严禁把 ResearchCardBatch / TradeDecisionBatch / StageEvalBatch 写入 finalOutput。
                %s""".formatted(action, PAPER_FINAL_OUTPUT_MAX, warehouseExtra);
    }

    /** 是否为 PAPER 家族场景。 */
    static boolean isPaper(AgentScenarioId scenarioId) {
        return scenarioId == AgentScenarioId.PAPER_RESEARCH
                || scenarioId == AgentScenarioId.PAPER_TRADER
                || scenarioId == AgentScenarioId.PAPER_WAREHOUSE_ANALYST
                || scenarioId == AgentScenarioId.PAPER_TRADE_EVALUATOR;
    }
}
