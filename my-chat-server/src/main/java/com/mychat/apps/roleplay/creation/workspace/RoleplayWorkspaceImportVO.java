package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;

/** 工作区导入任务展示对象；前端轮询到 SUCCEEDED 时带 result。 */
public record RoleplayWorkspaceImportVO(
        String id,
        String status,
        String jobId,
        String sourcePath,
        String configJson,
        RoleplayWorkspaceProgress progress,
        RoleplayWorkspacePayload result,
        String errorMessage,
        String savedCharacterId,
        String savedSessionId,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime finishedAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime updatedAt) {
}
