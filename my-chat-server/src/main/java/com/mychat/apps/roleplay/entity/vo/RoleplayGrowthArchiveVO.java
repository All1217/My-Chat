package com.mychat.apps.roleplay.entity.vo;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.time.LocalDateTime;
import java.util.List;

/** 角色复盘成长档案：按会话模式分组，各自最多最近 2 条。 */
public record RoleplayGrowthArchiveVO(
        List<Entry> story,
        List<Entry> companion) {

    /** 单条成长档案（来自一次成功复盘）。 */
    public record Entry(
            String id,
            String sessionId,
            String evaluationId,
            String conversationMode,
            String overallComment,
            List<String> improvements,
            List<String> flags,
            @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime createdAt) {
    }
}
