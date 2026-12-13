package com.mychat.apps.roleplay.entity.vo;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;
import java.util.List;

/** 角色卡展示对象。 */
public record RoleplayCardVO(
        String id,
        String name,
        String tagline,
        String summary,
        String description,
        String personality,
        String scenario,
        String firstMessage,
        String exampleDialogue,
        String systemPrompt,
        List<String> tags,
        String avatarUrl,
        String source,
        String builtinKey,
        String status,
        Integer cardVersion,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime updatedAt) {
}
