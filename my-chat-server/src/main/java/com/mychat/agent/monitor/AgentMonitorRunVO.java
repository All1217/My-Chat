package com.mychat.agent.monitor;

/** 通用运行明细行。 */
public record AgentMonitorRunVO(
        String id,
        String scenario,
        String status,
        String createdAt,
        String completedAt,
        Long durationMs,
        Long totalTokens,
        int stepCount,
        int toolCount,
        int pendingApprovals,
        String errorMessage) {
}
