package com.mychat.apps.papertrade.monitor;

import java.util.List;

/** 模拟炒股交易轮监测汇总；旧字段缺失时返回 null 并由前端显示“未知/样本不足”。 */
public record PaperTradeMonitorSummaryVO(
        int windowDays,
        String generatedAt,
        Totals totals,
        Rates rates,
        List<TrendPoint> trend,
        List<FailureStat> failures,
        List<DecisionSourceStat> decisionSources) {

    /** 固化集合。 */
    public PaperTradeMonitorSummaryVO {
        trend = trend == null ? List.of() : List.copyOf(trend);
        failures = failures == null ? List.of() : List.copyOf(failures);
        decisionSources = decisionSources == null ? List.of() : List.copyOf(decisionSources);
    }

    /** 计数。 */
    public record Totals(long runs, long terminal, long succeeded, long failed, long idle,
                         long retried, long contractPassed, long contractViolated,
                         long contractUnknown, long decisions, long orders) {
    }

    /** 比率；无样本为 null。 */
    public record Rates(Double success, Double idle, Double retry, Double contractPass) {
    }

    /** 每日趋势。 */
    public record TrendPoint(String date, long succeeded, long idle, long failed, long retried) {
    }

    /** 失败类型；unknown=true 表示旧数据未分类，不计入契约/重试分母。 */
    public record FailureStat(String failureClass, long count, boolean unknown) {
    }

    /** 决策来源。 */
    public record DecisionSourceStat(String source, long count) {
    }
}
