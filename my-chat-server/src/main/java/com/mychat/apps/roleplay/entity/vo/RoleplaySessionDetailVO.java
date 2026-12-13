package com.mychat.apps.roleplay.entity.vo;

/** 会话详情：会话 + 卡快照 + 最新评估。 */
public record RoleplaySessionDetailVO(
        RoleplaySessionVO session,
        RoleplayCardVO card,
        RoleplayEvaluationVO evaluation) {
}
