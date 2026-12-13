package com.mychat.apps.roleplay.safety;

import com.mychat.apps.roleplay.entity.dto.RoleplayCardRequest;
import org.springframework.stereotype.Component;

/** 角色卡创建/编辑 guardrail。 */
@Component
public class RoleplayCardGuard {

    private final RoleplayGuardRules rules;

    /** 注入规则表。 */
    public RoleplayCardGuard(RoleplayGuardRules rules) {
        this.rules = rules;
    }

    /** 校验卡片文本；命中直接抛异常，由 Controller 转 422。 */
    public void check(RoleplayCardRequest request) {
        StringBuilder text = new StringBuilder();
        append(text, request.name());
        append(text, request.tagline());
        append(text, request.description());
        append(text, request.personality());
        append(text, request.scenario());
        append(text, request.firstMessage());
        append(text, request.exampleDialogue());
        append(text, request.systemPrompt());
        GuardVerdict verdict = rules.checkCard(text.toString());
        if (!verdict.allowed()) {
            throw new RoleplayGuardException(verdict.rule(), verdict.message());
        }
    }

    /** 拼接可检查文本。 */
    private void append(StringBuilder text, String value) {
        if (value != null && !value.isBlank()) {
            text.append(value).append('\n');
        }
    }
}
