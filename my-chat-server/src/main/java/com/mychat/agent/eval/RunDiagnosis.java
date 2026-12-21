package com.mychat.agent.eval;

import java.util.List;

/**
 * 失败诊断结果（读时派生，不落快照表）。
 * <p>
 * 只包含可核对的失败事实与脱敏摘要；不返回系统提示、完整工具结果与密钥。
 */
public record RunDiagnosis(
        String runId,
        String scenario,
        String status,
        String failureCode,
        boolean degraded,
        String errorMessage,
        String rootCauseCode,
        String rootCauseTitle,
        String category,
        String severity,
        String explanation,
        String suggestion,
        String originStepId,
        Integer originStepIndex,
        Integer originAttempt,
        List<Attempt> attempts,
        List<Evidence> evidence,
        List<String> reproduce,
        boolean historicalLimited,
        String playbookVersion,
        boolean control) {

    /** 单次模型调用尝试（来自 MODEL span）。 */
    public record Attempt(int attempt, String stepId, String status, String error,
                          String failureKind, String rawOutputPreview, Long promptTokens,
                          Long completionTokens, Long elapsedMs, String modelName) {
    }

    /** 证据条目。 */
    public record Evidence(String kind, String ref, String summary) {
    }

    /** 固化集合，保证可安全跨线程传递。 */
    public RunDiagnosis {
        attempts = attempts == null ? List.of() : List.copyOf(attempts);
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
        reproduce = reproduce == null ? List.of() : List.copyOf(reproduce);
    }
}
