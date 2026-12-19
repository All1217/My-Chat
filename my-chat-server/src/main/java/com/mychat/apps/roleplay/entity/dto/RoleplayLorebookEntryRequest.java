package com.mychat.apps.roleplay.entity.dto;

import java.util.List;

/** 新增/编辑世界书条目的请求体；arc 缺省 ALL（通用）。 */
public record RoleplayLorebookEntryRequest(
        List<String> keys,
        String content,
        Integer priority,
        String position,
        Boolean enabled,
        String arc) {

    /** 兼容旧调用方/旧请求：未传 arc 视为 ALL。 */
    public RoleplayLorebookEntryRequest(
            List<String> keys, String content, Integer priority, String position, Boolean enabled) {
        this(keys, content, priority, position, enabled, null);
    }
}
