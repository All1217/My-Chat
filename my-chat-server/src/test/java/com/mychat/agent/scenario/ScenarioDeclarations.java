package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;

import java.util.List;

/** 测试侧声明清单；与 Spring 收集的 @Component 声明保持一致。 */
public final class ScenarioDeclarations {

    private static final List<AgentScenarioDeclaration> ALL = List.of(
            new MainChatScenario(),
            new RoleplayScenario(),
            new MarketAnalysisScenario(),
            new InterviewerScenario(),
            new PaperResearchScenario(),
            new PaperTraderScenario(),
            new PaperWarehouseAnalystScenario(),
            new PaperTradeEvaluatorScenario(),
            new WorkspaceAuditScenario(),
            new ContractReviewScenario(),
            new PaperTradeReviewScenario());

    /** 工具类不实例化。 */
    private ScenarioDeclarations() {
    }

    /** 全部声明。 */
    public static List<AgentScenarioDeclaration> all() {
        return ALL;
    }

    /** 全部声明产出的 Profile。 */
    public static List<AgentScenarioProfile> profiles() {
        return ALL.stream().map(AgentScenarioDeclaration::profile).toList();
    }

    /** 按枚举取 Profile。 */
    public static AgentScenarioProfile profile(AgentScenarioId scenarioId) {
        return ALL.stream()
                .map(AgentScenarioDeclaration::profile)
                .filter(profile -> profile.scenarioId() == scenarioId)
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("缺少场景声明: " + scenarioId));
    }
}
