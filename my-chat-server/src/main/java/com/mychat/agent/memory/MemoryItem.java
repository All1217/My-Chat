package com.mychat.agent.memory;

import java.util.Map;

/** 一条运行工作记忆；text 是给 Planner 的短文本，detail 存来源与统计。 */
public record MemoryItem(
        MemoryKind kind,
        String memKey,
        int stepIndex,
        MemoryStatus status,
        String text,
        Map<String, Object> detail,
        int originalChars) {

    /** 固化可空字段。 */
    public MemoryItem {
        if (kind == null) {
            throw new IllegalArgumentException("MemoryItem.kind 不能为空");
        }
        memKey = memKey == null ? "" : memKey;
        status = status == null ? MemoryStatus.ACTIVE : status;
        text = text == null ? "" : text;
        detail = detail == null ? Map.of() : Map.copyOf(detail);
        originalChars = Math.max(0, originalChars);
    }

    /** 是否应进入 Planner 事实/产物区。 */
    public boolean active() {
        return status == MemoryStatus.ACTIVE;
    }
}
