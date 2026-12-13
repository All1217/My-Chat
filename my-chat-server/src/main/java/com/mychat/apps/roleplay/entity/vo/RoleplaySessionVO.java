package com.mychat.apps.roleplay.entity.vo;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

/** 角色会话摘要。 */
public record RoleplaySessionVO(
        String id,
        String characterId,
        String characterName,
        String title,
        String status,
        Integer turnCount,
        String openingMessage,
        String evaluationId,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime startedAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime endedAt) {
}
