package com.mychat.agent.action;

import com.mychat.agent.api.AgentRunRequest;
import com.mychat.agent.runtime.AgentDecision;
import org.springframework.util.StringUtils;

/** Action Worker 的统一 ContextBundle 提示拼装。 */
public final class ActionPromptSupport {

    /**
     * 所有 action worker 共用的【输出契约】：worker 只交证据包，成稿由编排器汇总。
     * 以空行开头，便于统一拼到任意分支的提示正文之后。
     */
    private static final String OUTPUT_CONTRACT = """

            【输出契约】
            你是执行器，不是最终答复者；最终答复由编排器汇总。
            只输出以下四段，不要写成完整文章：
            1. 结论要点（不超过 5 条）
            2. 关键数据或原文摘录
            3. 来源（链接或工具名）
            4. 未覆盖或失败项
            不写寒暄、不写「已完成……」这类过程叙述、不给用户建议。
            整段答复控制在 2000 字以内，超出请压缩要点，不要粘贴整页结果。
            未拿到预期数据必须写进「未覆盖项」，不要用推测填充。
            """;

    private ActionPromptSupport() {
    }

    /** 优先使用工作集摘要，避免 Worker 再吃一遍完整回合上下文。 */
    public static String message(AgentRunRequest request, AgentDecision decision) {
        Object workerBrief = decision.parameters().get("workerBrief");
        if (workerBrief != null && StringUtils.hasText(String.valueOf(workerBrief))) {
            return withContract("""
                    【运行工作集摘要】
                    %s

                    【当前动作任务】
                    %s
                    """.formatted(workerBrief, decision.instruction()));
        }
        Object contextText = request.parameters().get("contextText");
        if (contextText != null && StringUtils.hasText(String.valueOf(contextText))) {
            return withContract("""
                    【本次运行上下文】
                    %s

                    【当前动作任务】
                    %s
                    """.formatted(contextText, decision.instruction()));
        }
        return withContract(StringUtils.hasText(decision.instruction())
                ? decision.instruction() : request.input());
    }

    /** 三条分支（工作集摘要 / 运行上下文 / 裸 instruction）共用同一段输出契约。 */
    private static String withContract(String prompt) {
        return prompt.endsWith("\n") ? prompt + OUTPUT_CONTRACT : prompt + "\n" + OUTPUT_CONTRACT;
    }
}
