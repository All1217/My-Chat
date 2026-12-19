package com.mychat.agent.runtime;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.api.AgentStepResult;
import org.springframework.util.StringUtils;

import java.util.List;

/** 角色扮演答复策略：优先取最后一次成功的 roleplay 动作观察，避免被 Planner 的 finalOutput 覆盖。 */
public class RoleplayAnswerPolicy implements AnswerPolicy {

    /** 与 RoleplayScenario.answerPolicy 对齐。 */
    @Override
    public String id() {
        return "roleplay";
    }

    /** 角色扮演的 roleplay 动作成功即本回合终态，不再请求 Planner 二次决策。 */
    @Override
    public boolean terminatesAfterAction(String actionId) {
        return "roleplay".equals(actionId);
    }

    /** 没有成功 roleplay 观察时不允许 finish 收尾，避免把占位「已回复」交付给用户。 */
    @Override
    public boolean allowsFinish(AgentDecision decision, List<AgentStepResult> steps) {
        if (steps == null) {
            return false;
        }
        for (AgentStepResult step : steps) {
            if (step != null
                    && "roleplay".equals(step.actionId())
                    && step.status() == AgentStepResult.Status.SUCCEEDED
                    && StringUtils.hasText(step.observation())) {
                return true;
            }
        }
        return false;
    }

    /** 取角色动作观察；没有动作时回退 finish 正文。 */
    @Override
    public String answer(AgentRunRequest request, AgentDecision decision, List<AgentStepResult> steps) {
        if (steps != null) {
            for (int index = steps.size() - 1; index >= 0; index--) {
                AgentStepResult step = steps.get(index);
                if (step != null
                        && "roleplay".equals(step.actionId())
                        && step.status() == AgentStepResult.Status.SUCCEEDED
                        && StringUtils.hasText(step.observation())) {
                    return step.observation();
                }
            }
        }
        if (decision != null && StringUtils.hasText(decision.finalOutput())) {
            return decision.finalOutput();
        }
        return "";
    }
}
