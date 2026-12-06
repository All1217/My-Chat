package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentRunContext;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.CompletionRequest;
import com.mychat.agent.api.ScenarioCompletionPolicy;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** 完成契约注册表按场景路由，未注册场景保持放行。 */
class ScenarioCompletionPolicyRegistryTest {

    /** 有策略时返回策略的拒绝原因。 */
    @Test
    void shouldReturnRegisteredPolicyReason() {
        ScenarioCompletionPolicy policy = new ScenarioCompletionPolicy() {
            /** 只作用于主聊天。 */
            @Override
            public AgentScenarioId scenarioId() {
                return AgentScenarioId.MAIN_CHAT;
            }

            /** 固定拒绝。 */
            @Override
            public String check(CompletionRequest request) {
                return "blocked";
            }
        };
        ScenarioCompletionPolicyRegistry registry =
                new ScenarioCompletionPolicyRegistry(List.of(policy));

        assertThat(registry.check(request(AgentScenarioId.MAIN_CHAT))).isEqualTo("blocked");
        assertThat(registry.check(request(AgentScenarioId.INTERVIEWER))).isNull();
    }

    /** 无策略时空注册表放行。 */
    @Test
    void shouldAllowWhenNoPolicyRegistered() {
        ScenarioCompletionPolicyRegistry registry =
                new ScenarioCompletionPolicyRegistry(List.of());

        assertThat(registry.check(request(AgentScenarioId.PAPER_TRADER))).isNull();
    }

    /** 构造完成请求。 */
    private CompletionRequest request(AgentScenarioId scenarioId) {
        AgentRunContext context = new AgentRunContext(
                "run-1", scenarioId, "chat", null, null, null, null, Map.of());
        AgentRunRequest request = new AgentRunRequest("goal", context, Map.of());
        AgentScenarioProfile profile = new AgentScenarioProfile(
                scenarioId, "test", Set.of(), Set.of(), 3, 3, "text", "direct");
        return new CompletionRequest(request, profile, List.of());
    }
}
