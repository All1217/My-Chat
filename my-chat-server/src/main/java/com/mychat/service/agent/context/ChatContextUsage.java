package com.mychat.service.agent.context;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 主聊天上下文用量快照：总量、窗口占比与四类拆分。
 * <p>拆分是估算值；{@code totalTokens} 可在回合结束时用供应商 promptUsage 校准。</p>
 */
public record ChatContextUsage(
        int totalTokens,
        int windowTokens,
        int percent,
        String source,
        boolean estimated,
        Map<String, Integer> breakdown,
        boolean canUndo,
        int tokensSaved) {

    /** 分类键：系统提示。 */
    public static final String SYSTEM = "systemPrompt";
    /** 分类键：工具定义。 */
    public static final String TOOLS = "toolDefinitions";
    /** 分类键：对话与记忆。 */
    public static final String DIALOGUE = "dialogueMemory";
    /** 分类键：工具结果。 */
    public static final String TOOL_RESULTS = "toolResults";
    /** 分类键：其他（模板/无法归类的固定开销）。 */
    public static final String OTHER = "other";

    /** 四类 + 其他的空分布。 */
    public static Map<String, Integer> emptyBreakdown() {
        Map<String, Integer> map = new LinkedHashMap<>();
        map.put(SYSTEM, 0);
        map.put(TOOLS, 0);
        map.put(DIALOGUE, 0);
        map.put(TOOL_RESULTS, 0);
        map.put(OTHER, 0);
        return map;
    }

    /** 用估算值构造。 */
    public static ChatContextUsage estimated(int totalTokens, int windowTokens,
                                             Map<String, Integer> breakdown) {
        return build(totalTokens, windowTokens, "estimated", true, breakdown, false, 0);
    }

    /** 用供应商 usage 校准总量；校准差额记入“其他”，并保留原拆分。 */
    public ChatContextUsage withProviderTotal(int providerPromptTokens) {
        if (providerPromptTokens <= 0 || providerPromptTokens == totalTokens) {
            return this;
        }
        Map<String, Integer> adjusted = fillOther(breakdown, providerPromptTokens);
        return build(providerPromptTokens, windowTokens, "provider", true, adjusted,
                canUndo, tokensSaved);
    }

    /** 压缩后更新节省量与撤销可用性。 */
    public ChatContextUsage withCompaction(int newTotal, int saved, boolean undoable) {
        Map<String, Integer> adjusted = fillOther(breakdown, Math.max(0, newTotal));
        return build(Math.max(0, newTotal), windowTokens, source, estimated,
                adjusted, undoable, Math.max(0, saved));
    }

    /** 按目标总量重算“其他”= 目标 − 其余分类之和，保证拆分之和等于总量。 */
    private static Map<String, Integer> fillOther(Map<String, Integer> source, int targetTotal) {
        Map<String, Integer> adjusted = new LinkedHashMap<>(source == null ? Map.of() : source);
        int nonOther = adjusted.entrySet().stream()
                .filter(e -> !OTHER.equals(e.getKey()) && e.getValue() != null)
                .mapToInt(Map.Entry::getValue)
                .sum();
        if (nonOther > targetTotal && nonOther > 0) {
            // 估算总量大于供应商 total 时按比例收敛，避免拆分之和超过总量
            double factor = (double) targetTotal / nonOther;
            int allocated = 0;
            for (Map.Entry<String, Integer> entry : adjusted.entrySet()) {
                if (OTHER.equals(entry.getKey()) || entry.getValue() == null) {
                    continue;
                }
                int scaled = (int) Math.floor(entry.getValue() * factor);
                entry.setValue(scaled);
                allocated += scaled;
            }
            adjusted.put(OTHER, Math.max(0, targetTotal - allocated));
            return adjusted;
        }
        adjusted.put(OTHER, Math.max(0, targetTotal - nonOther));
        return adjusted;
    }

    /** 校正历史快照：拆分之和与总量不一致时按总量重算“其他”。 */
    public ChatContextUsage normalized() {
        int sum = breakdown.values().stream().mapToInt(Integer::intValue).sum();
        if (sum == totalTokens) {
            return this;
        }
        return build(totalTokens, windowTokens, source, estimated,
                fillOther(breakdown, totalTokens), canUndo, tokensSaved);
    }

    /** 统一构造并补齐百分比。 */
    private static ChatContextUsage build(int total, int window, String source, boolean estimated,
                                          Map<String, Integer> breakdown,
                                          boolean canUndo, int saved) {
        int safeWindow = Math.max(1, window);
        int safeTotal = Math.max(0, total);
        int percent = (int) Math.round(safeTotal * 100.0 / safeWindow);
        Map<String, Integer> copy = new LinkedHashMap<>(emptyBreakdown());
        if (breakdown != null) {
            breakdown.forEach((key, value) -> {
                if (key != null && value != null && value > 0) {
                    copy.put(key, value);
                }
            });
        }
        return new ChatContextUsage(safeTotal, safeWindow, percent, source, estimated,
                copy, canUndo, saved);
    }
}
