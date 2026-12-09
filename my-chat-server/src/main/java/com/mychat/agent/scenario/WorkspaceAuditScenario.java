package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import org.springframework.stereotype.Component;

import java.util.Set;

/** 第 9 个场景：只读审计工作区，复用 general + file 动作。 */
@Component
public final class WorkspaceAuditScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.WORKSPACE_AUDIT)
            .version("phase5-v1")
            .allowedActions(Set.of("general", "file", "recall"))
            .allowedTools(Set.of("file"))
            .maxSteps(3)
            .maxToolCalls(2)
            .outputType("text")
            .answerPolicy("direct")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("ephemeral")
            .contextPolicy("default")
            .qualityPolicy("none")
            .systemConstraint("只读审计工作区；禁止写入、删除或执行命令。")
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 工作区审计 smoke 用例。 */
    @Override
    public String smokeCaseId() {
        return "workspace-audit-smoke-001";
    }
}
