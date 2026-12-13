package com.mychat.apps.roleplay.safety;

/** 角色扮演 guardrail 命中异常；Controller 转 422。 */
public class RoleplayGuardException extends RuntimeException {

    private final String rule;

    /** 记录规则编号与可解释文案。 */
    public RoleplayGuardException(String rule, String message) {
        super(message);
        this.rule = rule;
    }

    /** 命中规则编号。 */
    public String rule() {
        return rule;
    }
}
