package com.mychat.apps.roleplay.session;

import org.springframework.util.StringUtils;

import java.util.Locale;

/** 会话结束元数据常量与校验。 */
public final class RoleplaySessionEnd {

    public static final String ENDED_BY_USER = "USER";
    public static final String ENDED_BY_CHARACTER = "CHARACTER";

    public static final String REASON_USER_MANUAL = "USER_MANUAL";
    /** 角色在剧情中有明确理由自然离场/告别。 */
    public static final String REASON_NATURAL_EXIT = "NATURAL_EXIT";
    /** 用户持续冒犯/越过边界，角色明确不悦并退出。 */
    public static final String REASON_BOUNDARY_EXIT = "BOUNDARY_EXIT";

    private RoleplaySessionEnd() {
    }

    /** 仅允许角色主动结束的两种合法原因。 */
    public static String normalizeCharacterExitType(String raw) {
        if (!StringUtils.hasText(raw)) {
            throw new IllegalArgumentException("结束原因不能为空");
        }
        String value = raw.trim().toUpperCase(Locale.ROOT);
        if (REASON_NATURAL_EXIT.equals(value) || REASON_BOUNDARY_EXIT.equals(value)) {
            return value;
        }
        throw new IllegalArgumentException("结束原因仅支持 NATURAL_EXIT / BOUNDARY_EXIT");
    }
}
