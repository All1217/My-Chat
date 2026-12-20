package com.mychat.apps.roleplay.session;

import org.springframework.util.StringUtils;

import java.util.Locale;

/** 会话级对话模式：剧情演绎（STORY）与自由陪伴（COMPANION）。 */
public final class RoleplayConversationMode {

    /** 剧情演绎：场景 + 开场白 + 必填用户身份。 */
    public static final String STORY = "STORY";
    /** 自由陪伴：无开场白、无身份要求、自然聊天。 */
    public static final String COMPANION = "COMPANION";

    private RoleplayConversationMode() {
    }

    /** 严格解析模式：空白/缺省归一为 STORY；非法值拒绝。 */
    public static String normalize(String raw) {
        if (!StringUtils.hasText(raw)) {
            return STORY;
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (STORY.equals(value) || COMPANION.equals(value)) {
            return value;
        }
        throw new IllegalArgumentException("对话模式仅支持 STORY / COMPANION");
    }

    /** 读取旧数据/历史会话时容错：未知值按 STORY 兼容处理。 */
    public static String normalizeOrDefault(String raw) {
        try {
            return normalize(raw);
        } catch (Exception exception) {
            return STORY;
        }
    }

    /** 是否自由陪伴模式。 */
    public static boolean isCompanion(String raw) {
        return COMPANION.equals(normalizeOrDefault(raw));
    }
}
