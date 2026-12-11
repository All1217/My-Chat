package com.mychat.agent.memory;

import com.mychat.agent.context.ContextBudgetReport;

/** 装配后的工作集文本与预算诊断。 */
public record WorkingSet(
        String text,
        ContextBudgetReport budgetReport,
        String fingerprint,
        int chars,
        int tokens,
        int tokenBudget) {

    /** 兼容字符预算路径：token 信息缺省为 0。 */
    public WorkingSet(String text, ContextBudgetReport budgetReport,
                      String fingerprint, int chars) {
        this(text, budgetReport, fingerprint, chars, 0, 0);
    }

    /** 固化文本。 */
    public WorkingSet {
        text = text == null ? "" : text;
        chars = text.length();
        tokens = Math.max(0, tokens);
        tokenBudget = Math.max(0, tokenBudget);
    }
}
