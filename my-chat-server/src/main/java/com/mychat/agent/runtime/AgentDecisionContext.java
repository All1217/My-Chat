package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;

import java.util.List;

/** 决策器可见的不可变运行状态。 */
public record AgentDecisionContext(
        AgentRunRequest request,
        AgentScenarioProfile profile,
        List<AgentStepResult> completedSteps,
        int nextStepIndex,
        long elapsedMs,
        AgentUsageSink usageSink) {

    /** 默认不采集 usage 的空实现。 */
    public static final AgentUsageSink NOOP = (promptTokens, completionTokens, modelName) -> {
    };

    /** 固化步骤列表并兜底 usage 端口。 */
    public AgentDecisionContext {
        completedSteps = completedSteps == null ? List.of() : List.copyOf(completedSteps);
        usageSink = usageSink == null ? NOOP : usageSink;
    }

    /** 兼容仅关心循环状态的调用方。 */
    public AgentDecisionContext(
            AgentRunRequest request,
            AgentScenarioProfile profile,
            List<AgentStepResult> completedSteps,
            int nextStepIndex,
            long elapsedMs) {
        this(request, profile, completedSteps, nextStepIndex, elapsedMs, NOOP);
    }
}
