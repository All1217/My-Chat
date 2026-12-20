package com.mychat.apps.roleplay.entity.dto;

import org.springframework.util.StringUtils;

/**
 * 剧情模式用户身份：只描述“用户在这场戏里是谁”，不是角色卡事实。
 * <p>name/identity 必填，其余可选；长度在服务端校验，避免超长注入。</p>
 */
public record RoleplayUserPersona(
        String name,
        String identity,
        String relationship,
        String background,
        String appearance) {

    /** 校验并裁剪；返回不可变新对象。 */
    public RoleplayUserPersona validated() {
        String cleanName = required(name, 40, "你的称呼不能为空（40 字以内）");
        String cleanIdentity = required(identity, 120, "你的身份不能为空（120 字以内）");
        return new RoleplayUserPersona(
                cleanName,
                cleanIdentity,
                optional(relationship, 120, "与角色关系不能超过 120 字"),
                optional(background, 600, "身份背景不能超过 600 字"),
                optional(appearance, 300, "外貌/补充不能超过 300 字"));
    }

    private static String required(String raw, int max, String message) {
        String value = raw == null ? "" : raw.trim();
        if (!StringUtils.hasText(value)) {
            throw new IllegalArgumentException(message);
        }
        if (value.length() > max) {
            throw new IllegalArgumentException(message);
        }
        return value;
    }

    private static String optional(String raw, int max, String message) {
        String value = raw == null ? "" : raw.trim();
        if (value.length() > max) {
            throw new IllegalArgumentException(message);
        }
        return value.isEmpty() ? null : value;
    }
}
