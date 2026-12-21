package com.mychat.agent.eval;

import java.util.List;

/** 评估概览（看板「运行与评估 / 闭环与基线」数据源）：质量覆盖、事故、复核、成本、告警与待办。 */
public record AgentEvalOverviewVO(
        WindowInfo window,
        QualitySummary quality,
        IncidentSummary incidents,
        ReviewSummary reviews,
        CostSummary cost,
        List<AlertItem> alerts,
        List<TodoItem> todo) {

    /** 统计窗口。 */
    public record WindowInfo(int days, String from, String to, String zone) {
    }

    /** 质量覆盖汇总。 */
    public record QualitySummary(int eligible, int evaluated, int skipped, int missing, int evalFailed,
                                 int pass, int warn, int fail, Double passRate, Integer passRateN,
                                 List<QualityByScenario> byScenario,
                                 List<DefinitionQuality> byDefinition) {
    }

    /** 场景质量卡数据（按契约聚合；质量单位跟随场景）。 */
    public record QualityByScenario(String scenario, String unit, int eligible, int evaluated,
                                    int skipped, int missing, int evalFailed, int pass, int warn,
                                    int fail, Double passRate, Integer passRateN, String sampling,
                                    String note, List<String> skipReasons) {
    }

    /** 按定义覆盖率（口径目录视图）。 */
    public record DefinitionQuality(String definitionId, String family, String unit,
                                    List<String> scenarioScope, int eligible, int evaluated,
                                    int skipped, int missing, int evalFailed, int pass, int warn,
                                    int fail, Double passRate, Integer passRateN) {
    }

    /** 事故概览。 */
    public record IncidentSummary(int open, int triaged, int reproduced, int fixed, int verified,
                                  int closedInWindow, List<RootCauseCount> topRootCauses) {
    }

    /** 根因计数。 */
    public record RootCauseCount(String rootCauseCode, String label, int count) {
    }

    /** 人工复核概览。 */
    public record ReviewSummary(int pending, Double oldestPendingHours, int reviewed,
                                double overrideRate) {
    }

    /** 成本概览：生成 token 与评估 token 分列。 */
    public record CostSummary(long generationTokens, long evalTokens, double evalTokenRatio,
                              int weeklyEvalTokens, int weeklyTokenBudget,
                              boolean weeklyBudgetExceeded, List<RunCost> topRuns) {
    }

    /** 单 Run 成本。 */
    public record RunCost(String runId, String scenario, long tokens) {
    }

    /** 告警项。 */
    public record AlertItem(String code, String label, String severity, String message, int count) {
    }

    /** 待办项（首屏「待我处理」）。 */
    public record TodoItem(String type, String label, int count, Double oldestHours,
                           String target) {
    }

    /** 空概览（评估关闭/无服务时兜底）。 */
    public static AgentEvalOverviewVO empty(EvaluationWindow window) {
        return new AgentEvalOverviewVO(
                new WindowInfo(window.days(), window.from().toString(), window.to().toString(),
                        EvaluationWindow.ZONE.getId()),
                new QualitySummary(0, 0, 0, 0, 0, 0, 0, 0, null, 0, List.of(), List.of()),
                new IncidentSummary(0, 0, 0, 0, 0, 0, List.of()),
                new ReviewSummary(0, null, 0, 0.0),
                new CostSummary(0, 0, 0.0, 0, 0, false, List.of()),
                List.of(), List.of());
    }
}
