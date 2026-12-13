package com.mychat.apps.roleplay.entity.dto;

import java.util.List;
import java.util.Map;

/** 角色卡创建/编辑请求；字段名与前端表单一致。 */
public record RoleplayCardRequest(
        String name,
        String tagline,
        String description,
        String personality,
        String scenario,
        String firstMessage,
        String exampleDialogue,
        String systemPrompt,
        List<String> tags,
        String avatarUrl,
        Map<String, Object> extensions) {
}
