package com.mychat.apps.roleplay.entity.vo;

/** 会话篇章视图：storyArc 为会话冻结/覆盖后的生效篇章，characterArc 为角色当前篇章（仅供提示）。 */
public record RoleplaySessionArcVO(String storyArc, String characterArc) {
}
