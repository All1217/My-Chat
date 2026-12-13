package com.mychat.apps.roleplay.safety;

import org.springframework.stereotype.Component;

/** 用户输入 guardrail；命中即拒绝，不调模型、不写 Memory。 */
@Component
public class RoleplayInputGuard {

    private final RoleplayGuardRules rules;

    /** 注入规则表。 */
    public RoleplayInputGuard(RoleplayGuardRules rules) {
        this.rules = rules;
    }

    /** 校验本轮输入；命中抛异常。 */
    public void check(String prompt) {
        GuardVerdict verdict = rules.checkInput(prompt);
        if (!verdict.allowed()) {
            throw new RoleplayGuardException(verdict.rule(), verdict.message());
        }
    }
}
