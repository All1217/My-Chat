package com.mychat.agent.monitor;

import java.util.List;

/** 通用 Agent 运行汇总；只包含基础设施指标，不携带业务私有字段。 */
public record AgentMonitorSummaryVO(
        int windowDays,
        String scenario,
        String generatedAt,
        Totals totals,
        Metrics metrics,
        List<TrendPoint> trend,
        List<ScenarioStat> scenarios,
        List<FailureStat> failures) {

    /** 固化集合。 */
    public AgentMonitorSummaryVO {
        trend = trend == null ? List.of() : List.copyOf(trend);
        scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
        failures = failures == null ? List.of() : List.copyOf(failures);
    }

    /** 运行状态计数。 */
    public record Totals(long runs, long succeeded, long failed, long paused,
                         long waitingApproval, long pendingApprovals) {
    }

    /** 核心指标；无样本时为 null，前端显示“—”。 */
    public record Metrics(Double successRate, Long avgDurationMs, long totalTokens,
                          Long avgTokens, long steps, long tools) {
    }

    /** 每日趋势点。 */
    public record TrendPoint(String date, long succeeded, long failed, long paused) {
    }

    /** 场景对比。 */
    public record ScenarioStat(String scenario, long runs, Double successRate,
                               Long avgDurationMs, long tokens) {
    }

    /** 失败原因 Top；code 为空时表示历史 Run 的兜底分类。 */
    public record FailureStat(String code, String reason, long count) {
    }
}
