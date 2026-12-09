package com.mychat.agent.memory;

import com.mychat.agent.context.ContextBudgetReport;

/** 装配后的工作集文本与预算诊断。 */
public record WorkingSet(
        String text,
        ContextBudgetReport budgetReport,
        String fingerprint,
        int chars) {

    /** 固化文本。 */
    public WorkingSet {
        text = text == null ? "" : text;
        chars = text.length();
    }
}
