package com.mychat.agent.eval;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentRunResult;
import com.mychat.agent.api.AgentScenarioProfile;

/**
 * Run 结束后的评估钩子（由 DefaultAgentRuntime 在 applyQuality 之后调用）。
 * <p>实现必须 fail-open：钩子异常不得影响 Run 结果与响应。
 */
public interface AgentRunEvaluationHook {

    /** Run 结束（成功或失败）后触发；控制类终态由实现自行跳过。 */
    void afterRun(AgentRunRequest request, AgentScenarioProfile profile, AgentRunResult result);
}
