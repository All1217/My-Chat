package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioProfile;

/** Planner 强制规则与 finish 输出上限的唯一解析处，全部来自 Profile 声明。 */
public final class ScenarioPlanRules {

    /** 工具类不实例化。 */
    private ScenarioPlanRules() {
    }

    /** 返回场景的 Planner 强制规则；未声明或纯空白时为空串。 */
    public static String guidance(AgentScenarioProfile profile) {
        if (profile == null || profile.plannerGuidance() == null
                || profile.plannerGuidance().isBlank()) {
            return "";
        }
        return profile.plannerGuidance();
    }

    /** 返回 finish 时 finalOutput 的字数上限；0 表示不限制。 */
    public static int finalOutputLimit(AgentScenarioProfile profile) {
        return profile == null ? 0 : Math.max(0, profile.finalOutputLimit());
    }
}
