package com.mychat.agent.eval;

import com.mychat.entity.po.AgentEvalAssessment;

/** 评估结论视图（台账行 + 前端展示所需字段）。 */
public record AgentEvalAssessmentVO(
        String id,
        String definitionId,
        String family,
        String scenario,
        String subjectType,
        String subjectId,
        String runId,
        String businessRef,
        String evalKind,
        String triggerType,
        String evaluatorType,
        String evaluatorModel,
        String rubricVersion,
        String verdict,
        Double score,
        Double normalizedScore,
        java.util.List<Object> dimensions,
        java.util.List<Object> evidence,
        java.util.List<Object> flags,
        java.util.Map<String, Object> attributes,
        Double confidence,
        boolean manualReviewRequired,
        String reviewStatus,
        String humanVerdict,
        Double humanScore,
        String humanNote,
        String reviewedBy,
        String reviewedAt,
        String sampleReason,
        String skipReason,
        String incidentId,
        int tokens,
        Long elapsedMs,
        String errorMessage,
        String sourceType,
        String sourceId,
        String occurredAt,
        String createdAt,
        String finishedAt) {

    /** 从台账行转视图。 */
    public static AgentEvalAssessmentVO from(AgentEvalAssessment row) {
        return new AgentEvalAssessmentVO(
                row.getId(), row.getDefinitionId(), row.getFamily(), row.getScenario(),
                row.getSubjectType(), row.getSubjectId(), row.getRunId(), row.getBusinessRef(),
                row.getEvalKind(), row.getTriggerType(), row.getEvaluatorType(),
                row.getEvaluatorModel(), row.getRubricVersion(), row.getVerdict(),
                dbl(row.getScore()), dbl(row.getNormalizedScore()),
                row.getDimensions() == null ? java.util.List.of() : row.getDimensions(),
                row.getEvidence() == null ? java.util.List.of() : row.getEvidence(),
                row.getFlags() == null ? java.util.List.of() : row.getFlags(),
                row.getAttributes() == null ? java.util.Map.of() : row.getAttributes(),
                dbl(row.getConfidence()),
                Boolean.TRUE.equals(row.getManualReviewRequired()),
                row.getReviewStatus(), row.getHumanVerdict(), dbl(row.getHumanScore()),
                row.getHumanNote(), row.getReviewedBy(), str(row.getReviewedAt()),
                row.getSampleReason(), row.getSkipReason(), row.getIncidentId(),
                row.getTokens() == null ? 0 : row.getTokens(),
                row.getElapsedMs() == null ? 0L : row.getElapsedMs(),
                row.getErrorMessage(), row.getSourceType(), row.getSourceId(),
                str(row.getOccurredAt()), str(row.getCreatedAt()), str(row.getFinishedAt()));
    }

    /** BigDecimal → Double（空安全）。 */
    private static Double dbl(java.math.BigDecimal value) {
        return value == null ? null : value.doubleValue();
    }

    /** 时间转字符串（空安全）。 */
    private static String str(java.time.LocalDateTime value) {
        return value == null ? null : value.toString();
    }
}
