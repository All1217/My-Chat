package com.mychat.apps.roleplay.entity.vo;

/** 会话消息（来自 Session Memory）。 */
public record RoleplayMessageVO(
        int index,
        String role,
        String text) {
}
