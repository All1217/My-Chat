package com.mychat.apps.roleplay.lorebook;

import com.mychat.apps.roleplay.entity.vo.RoleplayLorebookEntryVO;

import java.util.List;

/** 世界书命中结果：按注入位置分组，供装配器加块与事件留痕。 */
public record RoleplayLorebookMatchResult(
        List<RoleplayLorebookEntryVO> before,
        List<RoleplayLorebookEntryVO> after) {

    /** 空命中。 */
    public static RoleplayLorebookMatchResult empty() {
        return new RoleplayLorebookMatchResult(List.of(), List.of());
    }

    /** 是否没有命中。 */
    public boolean isEmpty() {
        return before.isEmpty() && after.isEmpty();
    }

    /** 全部命中（before + after），用于事件与测试断言。 */
    public List<RoleplayLorebookEntryVO> all() {
        return java.util.stream.Stream.concat(before.stream(), after.stream()).toList();
    }
}
