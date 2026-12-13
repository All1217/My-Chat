package com.mychat.apps.roleplay.safety;

import java.util.List;

/** 角色扮演 guardrail 判定结果。 */
public record GuardVerdict(
        boolean allowed,
        String stage,
        String rule,
        List<String> matched,
        String message) {

    /** 放行。 */
    public static GuardVerdict allow(String stage) {
        return new GuardVerdict(true, stage, "", List.of(), "");
    }

    /** 拒绝/改写。 */
    public static GuardVerdict block(String stage, String rule, List<String> matched, String message) {
        return new GuardVerdict(false, stage, rule, matched == null ? List.of() : List.copyOf(matched), message);
    }
}
