package com.mychat.agent.memory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 单个 Run 的运行工作记忆：分区条目 + 最近步骤窗口。 */
public final class RunWorkingMemory {

    private final String runId;
    private final Map<String, MemoryItem> items = new LinkedHashMap<>();
    private final List<RecentStep> recent = new ArrayList<>();

    /** 绑定 Run。 */
    public RunWorkingMemory(String runId) {
        this.runId = runId == null ? "" : runId;
    }

    /** Run id。 */
    public String runId() {
        return runId;
    }

    /** 写入/覆盖一条记忆；同 kind + memKey 视为同一身份。 */
    public void add(MemoryItem item) {
        if (item == null) {
            return;
        }
        items.put(item.kind().name() + ":" + item.memKey(), item);
    }

    /** 写入最近步骤；同步骤号覆盖。 */
    public void addRecent(RecentStep step) {
        if (step == null) {
            return;
        }
        recent.removeIf(item -> item.index() == step.index());
        recent.add(step);
    }

    /** 某分区的全部条目（含废弃/被取代），按步骤号升序。 */
    public List<MemoryItem> items(MemoryKind kind) {
        return items.values().stream()
                .filter(item -> item.kind() == kind)
                .sorted(java.util.Comparator.comparingInt(MemoryItem::stepIndex))
                .toList();
    }

    /** 按 kind + memKey 查找。 */
    public MemoryItem find(MemoryKind kind, String memKey) {
        return items.get(kind.name() + ":" + memKey);
    }

    /** 某分区的活跃条目，按步骤号升序。 */
    public List<MemoryItem> active(MemoryKind kind) {
        return items.values().stream()
                .filter(item -> item.kind() == kind && item.active())
                .sorted(java.util.Comparator.comparingInt(MemoryItem::stepIndex))
                .toList();
    }

    /** 某分区的活跃条目，最新优先（供保头裁剪保留最新事实）。 */
    public List<MemoryItem> activeNewest(MemoryKind kind) {
        return items.values().stream()
                .filter(item -> item.kind() == kind && item.active())
                .sorted(java.util.Comparator.comparingInt(MemoryItem::stepIndex).reversed())
                .toList();
    }

    /** 某分区的全部条目，最新优先。 */
    public List<MemoryItem> itemsNewest(MemoryKind kind) {
        return items.values().stream()
                .filter(item -> item.kind() == kind)
                .sorted(java.util.Comparator.comparingInt(MemoryItem::stepIndex).reversed())
                .toList();
    }

    /** 最近步骤，按步骤号升序。 */
    public List<RecentStep> recent() {
        return recent.stream()
                .sorted(java.util.Comparator.comparingInt(RecentStep::index))
                .toList();
    }

    /** 去重键到步骤号的映射。 */
    public Map<String, Integer> dedupeKeys() {
        Map<String, Integer> keys = new LinkedHashMap<>();
        for (MemoryItem item : items.values()) {
            Object key = item.detail().get("dedupeKey");
            if (key != null) {
                keys.put(String.valueOf(key), item.stepIndex());
            }
        }
        return keys;
    }

    /** 条目数，供测试与账本。 */
    public int size() {
        return items.size();
    }

    /** 最近一步原文窗口。 */
    public record RecentStep(int index, String actionId, String status, String observation) {

        /** 固化可空字段。 */
        public RecentStep {
            actionId = actionId == null ? "" : actionId;
            status = status == null ? "" : status;
            observation = observation == null ? "" : observation;
        }
    }
}
