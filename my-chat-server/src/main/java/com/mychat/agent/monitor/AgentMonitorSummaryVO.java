package com.mychat.agent.monitor;

import com.mychat.agent.eval.AgentEvalOverviewVO;

import java.util.List;

/** 通用 Agent 运行汇总；运行口径 + 评估概览（质量/事故/复核/成本/告警/待办）。 */
public record AgentMonitorSummaryVO(
        int windowDays,
        String scenario,
        String generatedAt,
        Window window,
        Totals totals,
        Metrics metrics,
        List<TrendPoint> trend,
        List<ScenarioStat> scenarios,
        List<FailureStat> failures,
        AgentEvalOverviewVO evaluation) {

    /** 固化集合，保证可安全跨线程传递。 */
    public AgentMonitorSummaryVO {
        trend = trend == null ? List.of() : List.copyOf(trend);
        scenarios = scenarios == null ? List.of() : List.copyOf(scenarios);
        failures = failures == null ? List.of() : List.copyOf(failures);
    }

    /** 统一统计窗口（上海自然日）。 */
    public record Window(String from, String to, String zone) {
    }

    /** 运行状态计数；新增字段保持向后兼容。 */
    public record Totals(long runs, long succeeded, long failed, long paused,
                         long waitingApproval, long pendingApprovals,
                         long budgetExhausted, long guardPaused, long cancelled,
                         long pausedBySignal, long unresolved) {
    }

    /** 核心指标；无样本时为 null，前端显示“—”。 */
    public record Metrics(Double successRate, Integer successRateN,
                          Double successRateCiLow, Double successRateCiHigh,
                          Long avgDurationMs, Long p50DurationMs, Long maxDurationMs,
                          String durationBasis,
                          long totalTokens, Long avgTokens, long steps, long tools,
                          int actionSteps, int modelCalls, int toolCalls, int spanCount) {
    }

    /** 每日趋势点（failed 含 FAILED+BUDGET_EXHAUSTED；paused 含 PAUSED/WAITING_APPROVAL）。 */
    public record TrendPoint(String date, long succeeded, long failed, long paused, long other) {
    }

    /** 场景对比。 */
    public record ScenarioStat(String scenario, long runs, Double successRate, Integer successRateN,
                               Long avgDurationMs, long tokens) {
    }

    /** 失败根因 Top（按 rootCauseCode 聚合；异常终态，不含控制类/等待审批）。 */
    public record FailureStat(String code, String rootCauseCode, String reason, String hint,
                              String suggestion, String category, long count,
                              String latestRunId, String latestAt, List<String> scenarios,
                              List<String> regressionCaseIds) {
    }
}
