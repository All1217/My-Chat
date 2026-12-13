package com.mychat.apps.roleplay.safety;

import org.springframework.stereotype.Component;

/** 模型输出 guardrail；命中改写为角色内安全回应。 */
@Component
public class RoleplayOutputGuard {

    private final RoleplayGuardRules rules;

    /** 注入规则表。 */
    public RoleplayOutputGuard(RoleplayGuardRules rules) {
        this.rules = rules;
    }

    /** 检查并返回可流入前端的文本。 */
    public GuardedText sanitize(String reply) {
        GuardVerdict verdict = rules.checkOutput(reply);
        if (verdict.allowed()) {
            return new GuardedText(reply == null ? "" : reply, null);
        }
        return new GuardedText(RoleplayGuardRules.SAFE_DEFLECTION, verdict);
    }

    /** 清洗结果：文本 + 命中规则（未命中为 null）。 */
    public record GuardedText(String text, GuardVerdict verdict) {
    }
}
