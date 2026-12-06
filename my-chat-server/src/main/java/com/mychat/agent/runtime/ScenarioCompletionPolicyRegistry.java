package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentScenarioId;
import com.mychat.agent.api.CompletionRequest;
import com.mychat.agent.api.ScenarioCompletionPolicy;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** 按场景索引完成契约；未注册场景保持既有「无额外限制」行为。 */
@Component
public class ScenarioCompletionPolicyRegistry {

    private final Map<AgentScenarioId, ScenarioCompletionPolicy> policies;

    /** 收集业务注册的完成契约。 */
    public ScenarioCompletionPolicyRegistry(List<ScenarioCompletionPolicy> policies) {
        Map<AgentScenarioId, ScenarioCompletionPolicy> indexed =
                new EnumMap<>(AgentScenarioId.class);
        for (ScenarioCompletionPolicy policy : policies == null
                ? List.<ScenarioCompletionPolicy>of() : policies) {
            indexed.put(policy.scenarioId(), policy);
        }
        this.policies = Map.copyOf(indexed);
    }

    /** 返回拒绝原因；null 表示允许 finish。 */
    public String check(CompletionRequest request) {
        if (request == null || request.profile() == null) {
            return null;
        }
        ScenarioCompletionPolicy policy = policies.get(request.profile().scenarioId());
        return policy == null ? null : policy.check(request);
    }
}
