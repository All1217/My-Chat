package com.mychat.agent.eval;

import com.mychat.entity.po.AgentEvalIncident;

/** 事故视图：台账字段 + Playbook 的人话解释与建议。 */
public record AgentEvalIncidentVO(
        String id,
        String runId,
        String lastRunId,
        String scenario,
        String failureCode,
        String rootCauseCode,
        String rootCauseTitle,
        String rootCauseDetail,
        String category,
        String severity,
        String explanation,
        String suggestion,
        String fingerprint,
        int occurrenceCount,
        String evidenceStepId,
        String status,
        String caseRef,
        String fixNote,
        String verifiedBy,
        String verifiedAt,
        String firstSeenAt,
        String lastSeenAt,
        String closedAt,
        String createdAt,
        String updatedAt) {

    /** 从台账行与 Playbook 组装视图。 */
    public static AgentEvalIncidentVO from(AgentEvalIncident row) {
        FailurePlaybook.Entry entry = FailurePlaybook.get(row.getRootCauseCode());
        return new AgentEvalIncidentVO(
                row.getId(), row.getRunId(), row.getLastRunId(), row.getScenario(),
                row.getFailureCode(), row.getRootCauseCode(), entry.title(),
                row.getRootCauseDetail(), entry.category(), row.getSeverity(),
                entry.explanation(), entry.suggestion(), row.getFingerprint(),
                row.getOccurrenceCount() == null ? 0 : row.getOccurrenceCount(),
                row.getEvidenceStepId(), row.getStatus(), row.getCaseRef(), row.getFixNote(),
                row.getVerifiedBy(), str(row.getVerifiedAt()), str(row.getFirstSeenAt()),
                str(row.getLastSeenAt()), str(row.getClosedAt()), str(row.getCreatedAt()),
                str(row.getUpdatedAt()));
    }

    /** 时间转字符串（空安全）。 */
    private static String str(java.time.LocalDateTime value) {
        return value == null ? null : value.toString();
    }
}
