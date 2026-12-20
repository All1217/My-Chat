package com.mychat.apps.roleplay.entity.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.mychat.apps.roleplay.entity.dto.RoleplayUserPersona;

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
        String conversationMode,
        RoleplayUserPersona userPersona,
        String endedBy,
        String endReason,
        String endSummary,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime startedAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime endedAt) {

    /** 兼容旧构造：无模式字段时按剧情演绎、无身份处理。 */
    public RoleplaySessionVO(
            String id, String characterId, String characterName, String title, String status,
            Integer turnCount, String openingMessage, String evaluationId,
            LocalDateTime startedAt, LocalDateTime endedAt) {
        this(id, characterId, characterName, title, status, turnCount, openingMessage, evaluationId,
                "STORY", null, startedAt, endedAt);
    }

    /** 兼容 V43 构造：无结束元数据时按旧行为处理。 */
    public RoleplaySessionVO(
            String id, String characterId, String characterName, String title, String status,
            Integer turnCount, String openingMessage, String evaluationId,
            String conversationMode, RoleplayUserPersona userPersona,
            LocalDateTime startedAt, LocalDateTime endedAt) {
        this(id, characterId, characterName, title, status, turnCount, openingMessage, evaluationId,
                conversationMode, userPersona, null, null, null, startedAt, endedAt);
    }
}
