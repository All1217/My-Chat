package com.mychat.agent.action;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.runtime.AgentDecision;
import org.springframework.util.StringUtils;

/** Action Worker 的统一 ContextBundle 提示拼装。 */
public final class ActionPromptSupport {

    private ActionPromptSupport() {
    }

    /** 优先使用工作集摘要，避免 Worker 再吃一遍完整回合上下文。 */
    public static String message(AgentRunRequest request, AgentDecision decision) {
        Object workerBrief = decision.parameters().get("workerBrief");
        if (workerBrief != null && StringUtils.hasText(String.valueOf(workerBrief))) {
            return """
                    【运行工作集摘要】
                    %s

                    【当前动作任务】
                    %s
                    """.formatted(workerBrief, decision.instruction());
        }
        Object contextText = request.parameters().get("contextText");
        if (contextText != null && StringUtils.hasText(String.valueOf(contextText))) {
            return """
                    【本次运行上下文】
                    %s

                    【当前动作任务】
                    %s
                    """.formatted(contextText, decision.instruction());
        }
        return StringUtils.hasText(decision.instruction())
                ? decision.instruction() : request.input();
    }
}
