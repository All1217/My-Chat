package com.mychat.agent.scenario;

import com.mychat.agent.api.AgentScenarioDeclaration;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.runtime.AnswerPolicy;
import com.mychat.agent.runtime.RoleplayAnswerPolicy;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Set;

/** 角色扮演场景：无工具推理，独立上下文与记忆。 */
@Component
public final class RoleplayScenario implements AgentScenarioDeclaration {

    private static final AgentScenarioProfile PROFILE = AgentScenarioProfile
            .builder(AgentScenarioId.ROLEPLAY)
            .version("phase5-v1")
            .allowedActions(Set.of("roleplay"))
            .allowedTools(Set.of())
            .maxSteps(4)
            // plan2 修正：原 0 会让动作后必然超预算，动作路径到不了 finish
            .maxToolCalls(1)
            .outputType("text")
            .answerPolicy("roleplay")
            .workflowStrategy("orchestrator-workers")
            .memoryPolicy("isolated-conversation")
            .contextPolicy("roleplay")
            .qualityPolicy("none")
            .systemConstraint("严格保持角色设定；不得调用文件、搜索或 MCP 工具。每条回复只输出角色言行，不解释规则。")
            .plannerGuidance("""
                    【角色扮演强制规则】1) 本回合必须先调用 roleplay 动作生成角色回复；动作成功后本回合立即结束，系统以动作观察作为最终答复；
                    2) 不要重复调用 roleplay，也不需要再调用 finish（若调用 finish，finalOutput 只写「已回复」）；
                    3) 未调用 roleplay 直接 finish 会被系统拒绝并重试；不得把「已回复」作为给用户的答复；
                    4) 不调用工具、不输出 JSON 或元叙述。
                    """)
            .build();

    /** 返回声明的 Profile。 */
    @Override
    public AgentScenarioProfile profile() {
        return PROFILE;
    }

    /** 角色扮演 smoke 用例。 */
    @Override
    public String smokeCaseId() {
        return "roleplay-smoke-001";
    }

    /** 具名答复策略：取动作观察而非 Planner finalOutput。 */
    @Override
    public Optional<AnswerPolicy> additionalAnswerPolicy() {
        return Optional.of(new RoleplayAnswerPolicy());
    }
}
