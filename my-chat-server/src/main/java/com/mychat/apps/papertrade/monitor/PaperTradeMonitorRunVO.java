package com.mychat.apps.papertrade.monitor;

/** 交易轮监测明细行。 */
public record PaperTradeMonitorRunVO(
        String id,
        String createdAt,
        String finishedAt,
        String status,
        String roundOutcome,
        Integer aiAttempts,
        String contract,
        String failureClass,
        boolean emptyWithCandidates,
        int decisionCount,
        int orderCount,
        Long totalTokens,
        String agentRunId,
        Long durationMs,
        String errorMessage) {
}
