package com.mychat.agent.api;

/** 动作输出契约：代码级校验 observation，而不是只靠 Prompt 约定。 */
public interface ActionOutputContract {

    /** 适用动作 id。 */
    String actionId();

    /** 校验一次动作观察。 */
    ContractVerdict verify(AgentStepResult step);
}
