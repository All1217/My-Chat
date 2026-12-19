package com.mychat.apps.roleplay.entity.vo;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;
import java.util.List;

/** 世界书条目展示对象；arc=ALL 表示通用篇章。 */
public record RoleplayLorebookEntryVO(
        String id,
        String characterId,
        List<String> keys,
        String content,
        Integer priority,
        String position,
        Boolean enabled,
        String arc,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime updatedAt) {

    /** 兼容旧构造：未提供 arc 视为 ALL。 */
    public RoleplayLorebookEntryVO(
            String id, String characterId, List<String> keys, String content, Integer priority,
            String position, Boolean enabled, LocalDateTime createdAt, LocalDateTime updatedAt) {
        this(id, characterId, keys, content, priority, position, enabled, "ALL", createdAt, updatedAt);
    }
}
