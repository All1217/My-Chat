package com.mychat.agent.tool;

import java.util.ArrayList;
import java.util.List;

/** 一次 Worker 执行内的工具调用计数与工具名，供动作步骤元数据与 TOOL Span 使用。 */
public final class ToolInvocationContext {

    private static final ThreadLocal<Holder> CTX = new ThreadLocal<>();

    private ToolInvocationContext() {
    }

    /** 进入一次 Worker 执行区间。 */
    public static void enter(String runId, int stepIndex) {
        CTX.set(new Holder(runId, stepIndex));
    }

    /** 离开区间并清理。 */
    public static void clear() {
        CTX.remove();
    }

    /** 记录一次真实工具调用。 */
    public static void record(String toolName, long elapsedMs) {
        Holder holder = CTX.get();
        if (holder == null) {
            return;
        }
        holder.count++;
        holder.names.add(toolName == null ? "" : toolName);
        holder.elapsedMs += Math.max(0, elapsedMs);
    }

    /** 当前区间的工具调用次数。 */
    public static int count() {
        Holder holder = CTX.get();
        return holder == null ? 0 : holder.count;
    }

    /** 当前区间调用过的工具名（按调用顺序）。 */
    public static List<String> names() {
        Holder holder = CTX.get();
        return holder == null ? List.of() : List.copyOf(holder.names);
    }

    /** 当前区间工具调用总耗时（毫秒）。 */
    public static long elapsedMs() {
        Holder holder = CTX.get();
        return holder == null ? 0L : holder.elapsedMs;
    }

    /** 区域内的可变计数。 */
    private static final class Holder {

        private final String runId;
        private final int stepIndex;
        private final List<String> names = new ArrayList<>();
        private int count;
        private long elapsedMs;

        private Holder(String runId, int stepIndex) {
            this.runId = runId;
            this.stepIndex = stepIndex;
        }
    }
}
