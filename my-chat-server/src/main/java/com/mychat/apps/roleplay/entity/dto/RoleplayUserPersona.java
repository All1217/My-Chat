package com.mychat.apps.roleplay.entity.dto;

import org.springframework.util.StringUtils;

/**
 * 用户人设：只描述“用户在这场戏里是谁”，不是角色卡事实。
 * <p>STORY 模式 name/identity 必填；COMPANION 模式整体可选、可只填部分字段。
 * 长度在服务端校验，避免超长注入。</p>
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

    /** 自由陪伴模式可选人设：校验长度、裁剪空白；全空返回 null，允许只填部分字段。 */
    public RoleplayUserPersona validatedOptional() {
        String cleanName = optional(name, 40, "你的称呼不能超过 40 字");
        String cleanIdentity = optional(identity, 120, "你的身份不能超过 120 字");
        String cleanRelationship = optional(relationship, 120, "与角色关系不能超过 120 字");
        String cleanBackground = optional(background, 600, "身份背景不能超过 600 字");
        String cleanAppearance = optional(appearance, 300, "外貌/补充不能超过 300 字");
        if (cleanName == null && cleanIdentity == null && cleanRelationship == null
                && cleanBackground == null && cleanAppearance == null) {
            return null;
        }
        return new RoleplayUserPersona(cleanName, cleanIdentity, cleanRelationship,
                cleanBackground, cleanAppearance);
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
