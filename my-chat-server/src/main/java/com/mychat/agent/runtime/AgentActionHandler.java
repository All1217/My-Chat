package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentAction;
import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;

import java.util.Set;

/** 可注册动作的执行端口。 */
public interface AgentActionHandler {

    /** 动作描述。 */
    AgentAction action();

    /** 动作会挂载的工具组 id；用于审批前置判定与启动校验。 */
    default Set<String> toolGroups() {
        return Set.of();
    }

    /** 执行单步并返回结构化观察。 */
    AgentStepResult handle(AgentRunRequest request, AgentDecision decision, int stepIndex);
}
