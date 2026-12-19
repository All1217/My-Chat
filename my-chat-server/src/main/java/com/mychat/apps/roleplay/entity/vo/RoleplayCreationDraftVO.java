package com.mychat.apps.roleplay.entity.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.mychat.apps.roleplay.creation.RoleplayCreationPayload;

import java.time.LocalDateTime;
import java.util.List;

/** 创作草稿展示对象。 */
public record RoleplayCreationDraftVO(
        String id,
        String status,
        String jobId,
        List<String> sourceFiles,
        RoleplayCreationPayload draft,
        String errorMessage,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime finishedAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime updatedAt) {
}
