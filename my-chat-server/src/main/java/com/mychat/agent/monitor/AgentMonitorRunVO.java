package com.mychat.agent.monitor;

/** 通用运行明细行：运行事实 + 根因 + 质量结论 + 事故状态 + 评估关联。 */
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
        String errorMessage,
        String failureCode,
        boolean degraded,
        Integer actionSteps,
        int modelCalls,
        int spanCount,
        String rootCauseCode,
        String rootCauseTitle,
        String incidentId,
        String incidentStatus,
        String qualityVerdict,
        Double qualityScore,
        String qualityDefinitionId,
        String qualitySkipReason,
        String reviewStatus,
        String businessLabel,
        String businessRef,
        Integer attemptNo) {
}
