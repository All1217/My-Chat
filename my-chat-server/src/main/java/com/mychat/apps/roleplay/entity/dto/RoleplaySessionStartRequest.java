package com.mychat.apps.roleplay.entity.dto;

/** 开新会话请求：会话模式 + 剧情模式的用户身份（自由陪伴可不传身份）。 */
public record RoleplaySessionStartRequest(
        String conversationMode,
        RoleplayUserPersona userPersona) {

    /** 兼容旧调用：仅传模式（无身份）。 */
    public RoleplaySessionStartRequest(String conversationMode) {
        this(conversationMode, null);
    }
}
