package com.mychat.agent.eval;

import java.util.regex.Pattern;

/** 评估/诊断文本的脱敏、截断与预览工具；不用于公开时间线（公开时间线仍走 PublicProgressAdapter）。 */
public final class AgentEvalSanitizer {

    /** 与 PublicProgressAdapter 一致的密钥形态掩码。 */
    private static final Pattern SECRET = Pattern.compile(
            "(?i)(api[_-]?key|password|token|authorization)\\s*[:=]\\s*[^\\s,;]+");

    /** 工具类不实例化。 */
    private AgentEvalSanitizer() {
    }

    /** 对密钥形态做掩码，不改变其它文本。 */
    public static String redact(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        return SECRET.matcher(value).replaceAll("$1=[REDACTED]");
    }

    /** 截断到最大长度，超出加省略号。 */
    public static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        if (max <= 0 || value.length() <= max) {
            return value;
        }
        return value.substring(0, max) + "…";
    }

    /** 脱敏后截断，用于失败原始输出预览。 */
    public static String preview(String value, int max) {
        return truncate(redact(value).trim(), max);
    }

    /** 错误/摘要文本：脱敏并截断到 300 字。 */
    public static String errorSummary(String value) {
        return truncate(redact(value).trim(), 300);
    }
}
