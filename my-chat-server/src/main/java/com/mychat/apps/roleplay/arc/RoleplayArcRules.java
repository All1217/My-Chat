package com.mychat.apps.roleplay.arc;

import org.springframework.util.StringUtils;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 角色扮演篇章（story arc）标识规则：ALL 保留为通用；其余为 1–32 位字母/数字/下划线/连字符。
 * <p>只做格式与匹配规则，不硬编码具体作品篇章；Re0 约定使用 chapter010 / chapter020。
 */
public final class RoleplayArcRules {

    /** 通用篇章：对所有会话生效。 */
    public static final String ALL = "ALL";

    /** 合法篇章标识：1–32 位字母/数字/下划线/连字符（ALL 单独归一）。 */
    private static final Pattern ARC_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,32}$");

    private RoleplayArcRules() {
    }

    /** 归一化：空值→ALL；ALL 忽略大小写统一为 ALL；其余仅 trim。 */
    public static String normalize(String raw) {
        if (!StringUtils.hasText(raw)) {
            return ALL;
        }
        String value = raw.trim();
        return ALL.equalsIgnoreCase(value) ? ALL : value;
    }

    /** 校验并返回归一化后的篇章标识；非法抛 400 可读错误。 */
    public static String validate(String raw) {
        String value = normalize(raw);
        if (!ALL.equals(value) && !ARC_PATTERN.matcher(value).matches()) {
            throw new IllegalArgumentException("篇章标识需为 1–32 位字母/数字/下划线/连字符，或 ALL");
        }
        return value;
    }

    /** 判断绑定/条目的篇章是否在生效篇章下可用：ALL 恒匹配，其余需完全相等。 */
    public static boolean matches(String rowArc, String effectiveArc) {
        String row = normalize(rowArc);
        return ALL.equals(row) || row.equals(normalize(effectiveArc));
    }

    /** 展示用：ALL 表示通用。 */
    public static String display(String raw) {
        String value = normalize(raw);
        return ALL.equals(value) ? "通用" : value;
    }
}
