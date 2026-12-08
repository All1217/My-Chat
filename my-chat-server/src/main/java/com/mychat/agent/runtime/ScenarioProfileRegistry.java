package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 按场景解析并校验 Agent Profile；生产只收声明，测试可用静态工厂注入 Profile。 */
@Component
public class ScenarioProfileRegistry {

    private final Map<AgentScenarioId, AgentScenarioProfile> profiles;
    private final Collection<AgentScenarioDeclaration> declarations;

    /** 生产装配：只收集场景声明。 */
    @Autowired
    public ScenarioProfileRegistry(List<AgentScenarioDeclaration> declarations) {
        this(declarations, List.of());
    }

    /** 内部双源构造：仅供静态工厂复用。 */
    private ScenarioProfileRegistry(List<AgentScenarioDeclaration> declarations,
                                    List<AgentScenarioProfile> profiles) {
        Map<AgentScenarioId, AgentScenarioProfile> indexed = new EnumMap<>(AgentScenarioId.class);
        List<AgentScenarioDeclaration> accepted = new ArrayList<>();
        for (AgentScenarioDeclaration declaration : declarations == null
                ? List.<AgentScenarioDeclaration>of() : declarations) {
            index(indexed, declaration.profile());
            accepted.add(declaration);
        }
        for (AgentScenarioProfile profile : profiles == null
                ? List.<AgentScenarioProfile>of() : profiles) {
            index(indexed, profile);
        }
        this.profiles = Map.copyOf(indexed);
        this.declarations = List.copyOf(accepted);
    }

    /** 测试入口：只有 Profile 时包装成匿名声明。 */
    public static ScenarioProfileRegistry ofProfiles(List<AgentScenarioProfile> profiles) {
        return new ScenarioProfileRegistry(List.of(), profiles);
    }

    /** 测试入口：声明与 Profile 同时存在，用于验证重复 ID 失败。 */
    public static ScenarioProfileRegistry of(List<AgentScenarioDeclaration> declarations,
                                             List<AgentScenarioProfile> profiles) {
        return new ScenarioProfileRegistry(declarations, profiles);
    }

    /** 索引单个 Profile，重复即失败。 */
    private static void index(Map<AgentScenarioId, AgentScenarioProfile> indexed,
                              AgentScenarioProfile profile) {
        if (profile == null) {
            throw new IllegalStateException("Agent Profile 不能为空");
        }
        if (indexed.putIfAbsent(profile.scenarioId(), profile) != null) {
            throw new IllegalStateException("重复 Agent Profile: " + profile.scenarioId());
        }
    }

    /** 获取场景 Profile。 */
    public AgentScenarioProfile require(AgentScenarioId scenarioId) {
        AgentScenarioProfile profile = profiles.get(scenarioId);
        if (profile == null) {
            throw new IllegalArgumentException("未注册 Agent Profile: " + scenarioId);
        }
        return profile;
    }

    /** 返回已注册 Profile 快照。 */
    public Collection<AgentScenarioProfile> all() {
        return profiles.values();
    }

    /** 返回已登记的声明；供答复策略派生与覆盖检查使用。 */
    public Collection<AgentScenarioDeclaration> declarations() {
        return declarations;
    }
}
