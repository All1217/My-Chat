package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;
import com.mychat.agent.api.AgentStepResult;

import java.util.List;

/** 可按场景选择的工作流执行策略。 */
public interface WorkflowStrategy {

    /** 策略 ID。 */
    String id();

    /** 执行策略。 */
    AgentRunResult run(AgentRunRequest request, AgentScenarioProfile profile);

    /** 从已完成步骤继续执行；未覆写恢复策略的实现必须显式失败，避免静默重放。 */
    default AgentRunResult run(AgentRunRequest request, AgentScenarioProfile profile,
                               List<AgentStepResult> completedSteps) {
        throw new UnsupportedOperationException("当前工作流策略不支持恢复: " + id());
    }
}
