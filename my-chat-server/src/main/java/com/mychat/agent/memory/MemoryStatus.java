package com.mychat.agent.memory;

/** 记忆条目状态；SUPERSEDED/REFUTED/DUPLICATE 都不再进 Planner 事实区。 */
public enum MemoryStatus {
    ACTIVE,
    SUPERSEDED,
    REFUTED,
    DUPLICATE
}
