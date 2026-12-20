package com.mychat.apps.roleplay.entity.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/** 角色主动结束对话的结构化判定结果。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoleplayEndDecision(
        Boolean shouldEnd,
        String endType,
        String reason,
        String summary,
        Double confidence) {
}
