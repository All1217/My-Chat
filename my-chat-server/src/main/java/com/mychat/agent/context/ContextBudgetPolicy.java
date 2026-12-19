package com.mychat.agent.context;

import java.util.Map;

/** ContextAssembler 的总预算与槽位预算。Phase 1 使用字符近似，后续可替换为 token 计数。 */
public record ContextBudgetPolicy(
        int maxTotalChars,
        Map<String, Integer> slotLimits) {

    /** 固化预算配置。 */
    public ContextBudgetPolicy {
        if (maxTotalChars < 1) {
            throw new IllegalArgumentException("上下文总预算必须大于 0");
        }
        slotLimits = slotLimits == null ? Map.of() : Map.copyOf(slotLimits);
        if (slotLimits.values().stream().anyMatch(v -> v == null || v < 1)) {
            throw new IllegalArgumentException("上下文槽位预算必须大于 0");
        }
    }

    /** 返回槽位预算；未配置时沿用块自身上限。 */
    public int limitFor(ContextBlock block) {
        return Math.min(block.maxChars(), slotLimits.getOrDefault(block.slot(), block.maxChars()));
    }

    /** 主聊天正式上下文预算。 */
    public static ContextBudgetPolicy mainChat() {
        return new ContextBudgetPolicy(32_000, Map.of(
                "user.goal", 8_000,
                "upload.turn", 16_000,
                "memory.summary", 1_800,
                "memory.recent", 4_000,
                "knowledge.context", 8_000,
                "tool.observations", 8_000,
                "workspace.dir", 500));
    }

    /** 角色扮演预算：人设与近期对话优先，卡面再长也不挤掉历史。 */
    public static ContextBudgetPolicy roleplay() {
        return new ContextBudgetPolicy(24_000, Map.of(
                "world.lore.before", 1_500,
                "system.role", 8_000,
                "system.safety", 1_500,
                "system.examples", 4_000,
                "world.lore.after", 3_000,
                "world.knowledge", 6_000,
                "memory.dialogue", 8_000,
                "user.goal", 2_000));
    }

    /** 运行工作集预算：目标 pinned，事实/产物优先，旧步由 priority 自然让位。 */
    public static ContextBudgetPolicy workingMemory(int totalChars) {
        return new ContextBudgetPolicy(totalChars, Map.of(
                "run.goal", 900,
                "run.facts", 1_400,
                "run.artifacts", 900,
                "run.discarded", 300,
                "run.plan", 300));
    }
}
