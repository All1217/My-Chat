package com.mychat.agent.api;

/** 场景完成契约：由业务实现「什么算合法终态」，infra 只负责询问。 */
public interface ScenarioCompletionPolicy {

    /** 适用场景。 */
    AgentScenarioId scenarioId();

    /** 返回 null 表示允许 finish；非空字符串为拒绝原因（会触发 Planner 重试）。 */
    String check(CompletionRequest request);
}
