package com.mychat.agent.api;

/** 场景声明：一个场景一份声明，plan2 将其作为单一写点；plan1 只建立空管线。 */
public interface AgentScenarioDeclaration {

    /** 声明产出的运行期 Profile。 */
    AgentScenarioProfile profile();

    /** 对应的评测 smoke 用例 id；空串表示暂未登记。 */
    default String smokeCaseId() {
        return "";
    }
}
