package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import org.springframework.stereotype.Component;

import java.util.Set;

/** 第 10 个场景：合同条款审阅，只写声明、不新建动作。 */
@Component
public final class ContractReviewScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.CONTRACT_REVIEW)
            .version("phase5-v1")
            .allowedActions(Set.of("general"))
            .allowedTools(Set.of())
            .maxSteps(3)
            .maxToolCalls(2)
            .outputType("text")
            .answerPolicy("direct")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("ephemeral")
            .contextPolicy("default")
            .qualityPolicy("none")
            .systemConstraint("逐条对照合同条款给出风险等级与修改建议；不得编造未提供的条款。")
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 合同审阅 smoke 用例。 */
    @Override
    public String smokeCaseId() {
        return "contract-review-smoke-001";
    }
}
