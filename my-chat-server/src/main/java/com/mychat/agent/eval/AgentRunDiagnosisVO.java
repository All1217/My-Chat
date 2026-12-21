package com.mychat.agent.eval;

import com.mychat.vo.AgentRunSummaryVO;

import java.util.List;
import java.util.Map;

/** 诊断抽屉数据：Run 摘要 + 根因诊断 + 事故 + 评估记录 + 业务关联。 */
public record AgentRunDiagnosisVO(
        AgentRunSummaryVO run,
        RunDiagnosis diagnosis,
        AgentEvalIncidentVO incident,
        List<AgentEvalAssessmentVO> assessments,
        List<AgentEvalAssessmentVO> sessionAssessments,
        List<EvaluationLinkResolver.LinkedObject> links,
        Map<String, Object> businessSummary) {
}
