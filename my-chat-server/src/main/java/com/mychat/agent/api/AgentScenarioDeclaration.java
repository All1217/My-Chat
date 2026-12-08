package com.mychat.agent.api;

import com.mychat.agent.runtime.AnswerPolicy;

import java.util.Optional;

/** 场景声明：一个场景一份声明，plan2 将其作为单一写点。 */
public interface AgentScenarioDeclaration {

    /** 声明产出的运行期 Profile。 */
    AgentScenarioProfile profile();

    /** 声明额外提供的答复策略；默认不提供，复用 @Component 的 main-chat/direct。 */
    default Optional<AnswerPolicy> additionalAnswerPolicy() {
        return Optional.empty();
    }

    /** 对应的评测 smoke 用例 id；空串表示暂未登记。 */
    default String smokeCaseId() {
        return "";
    }
}
