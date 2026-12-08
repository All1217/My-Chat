package com.mychat.agent.eval;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.scenario.ScenarioDeclarations;

import java.util.List;

/** 测试侧的真实场景 Profile 入口，统一从声明读取。 */
public final class RealScenarioProfiles {

    /** 工具类不实例化。 */
    private RealScenarioProfiles() {
    }

    /** 按枚举取真实 Profile；未覆盖的枚举直接失败，避免静默新增场景。 */
    public static AgentScenarioProfile of(AgentScenarioId scenarioId) {
        return ScenarioDeclarations.profile(scenarioId);
    }

    /** 全部正式场景。 */
    public static List<AgentScenarioProfile> all() {
        return ScenarioDeclarations.profiles();
    }
}
