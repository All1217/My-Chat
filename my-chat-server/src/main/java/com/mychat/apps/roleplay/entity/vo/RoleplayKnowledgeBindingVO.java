package com.mychat.apps.roleplay.entity.vo;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

/** 角色/会话知识库绑定展示对象；arc=ALL 表示通用篇章。 */
public record RoleplayKnowledgeBindingVO(
        String id,
        String ownerType,
        String ownerId,
        String kbId,
        String kbName,
        Integer priority,
        Boolean enabled,
        String arc,
        Boolean arcScoped,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime updatedAt) {

    /** 兼容旧构造：未提供 arc 视为 ALL。 */
    public RoleplayKnowledgeBindingVO(
            String id, String ownerType, String ownerId, String kbId, String kbName,
            Integer priority, Boolean enabled, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this(id, ownerType, ownerId, kbId, kbName, priority, enabled, "ALL", createdAt, updatedAt);
    }

    /** 兼容旧构造：未提供 arcScoped 视为整库生效。 */
    public RoleplayKnowledgeBindingVO(
            String id, String ownerType, String ownerId, String kbId, String kbName,
            Integer priority, Boolean enabled, String arc,
            LocalDateTime createdAt, LocalDateTime updatedAt) {
        this(id, ownerType, ownerId, kbId, kbName, priority, enabled, arc, false, createdAt, updatedAt);
    }
}
