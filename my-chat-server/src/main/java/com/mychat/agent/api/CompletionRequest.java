package com.mychat.agent.api;

import java.util.List;

/** 完成契约可见的只读运行快照。 */
public record CompletionRequest(
        AgentRunRequest request,
        AgentScenarioProfile profile,
        List<AgentStepResult> steps) {

    /** 固化步骤列表。 */
    public CompletionRequest {
        steps = steps == null ? List.of() : List.copyOf(steps);
    }
}
