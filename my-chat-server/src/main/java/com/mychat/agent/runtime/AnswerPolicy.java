package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;

import java.util.List;

/** 将终止决策与步骤观察转换为最终输出。 */
public interface AnswerPolicy {

    /** 策略 ID，对应 AgentScenarioProfile.answerPolicy。 */
    String id();

    /** 生成最终输出。 */
    String answer(AgentRunRequest request, AgentDecision finishDecision, List<AgentStepResult> steps);

    /**
     * 该动作成功后是否直接终止本回合并以观察作为最终输出。
     * <p>默认 false，保持其它场景“动作后再由 Planner finish”的既有语义；角色扮演由
     * {@link RoleplayAnswerPolicy} 对 roleplay 动作返回 true，避免模型重复调用动作触发预算降级。
     */
    default boolean terminatesAfterAction(String actionId) {
        return false;
    }

    /**
     * 是否允许以当前 finish 决策收尾。
     * <p>默认允许；需要“先有成功动作观察”才能收尾的策略（如角色扮演）可返回 false，
     * 由 AgentLoop 驳回后重试，避免把占位 finalOutput（如「已回复」）直接交付给用户。
     */
    default boolean allowsFinish(AgentDecision decision, List<AgentStepResult> steps) {
        return true;
    }
}
