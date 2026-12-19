package com.mychat.apps.roleplay.entity.dto;

import java.util.List;

/** 替换角色/会话知识库绑定的请求体；items 为空表示清空。 */
public record RoleplayKnowledgeBindingRequest(List<BindingItem> items) {

    /** 单条绑定：kbId 必填，priority 越小越先，enabled 缺省 true，arc 缺省 ALL。 */
    public record BindingItem(
            String kbId,
            Integer priority,
            Boolean enabled,
            String arc) {

        /** 兼容旧调用方/旧请求：未传 arc 视为 ALL（通用）。 */
        public BindingItem(String kbId, Integer priority, Boolean enabled) {
            this(kbId, priority, enabled, null);
        }
    }
}
