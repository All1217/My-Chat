package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentMetaPolicy;
import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import org.springframework.stereotype.Component;

import java.util.Set;

/** 主聊天场景：通用工具 + 长上下文，不暴露模拟炒股工具。 */
@Component
public final class MainChatScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.MAIN_CHAT)
            .version("phase4-v1")
            .allowedActions(Set.of("general", "file", "search", "retrieve_kb", "shell",
                    "recall", "read_artifact", "search_evidence"))
            .allowedTools(Set.of("file", "web-search", "mcp", "shell"))
            .maxSteps(6)
            .maxToolCalls(8)
            .outputType("text")
            .answerPolicy("main-chat")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("main-conversation")
            .contextPolicy("main-chat")
            .qualityPolicy("main-chat")
            .meta(AgentMetaPolicy.builder()
                    .mode(AgentMetaPolicy.Mode.SHADOW)
                    .budgetPolicy(AgentMetaPolicy.BudgetPolicy.FIXED)
                    .maxMetaCalls(3)
                    .stopAuthority(AgentMetaPolicy.StopAuthority.MODEL_FIRST)
                    .reflectionPolicy(AgentMetaPolicy.ReflectionPolicy.PRE_DELIVERY)
                    .reflectionVetoLimit(1)
                    .build())
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 现有主聊天最小路径用例。 */
    @Override
    public String smokeCaseId() {
        return "main-normal-001";
    }
}
