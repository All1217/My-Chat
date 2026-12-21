package com.mychat.agent.eval;

import com.mychat.entity.po.AgentEvalDefinition;

import java.util.List;
import java.util.Map;

/** 评估定义目录视图（口径/版本/范围/指标刻度/rubric/状态）。 */
public record AgentEvalDefinitionVO(
        String id,
        String family,
        String definitionKey,
        String version,
        List<Object> scenarioScope,
        List<Object> metricSchema,
        Map<String, Object> rubric,
        String status,
        boolean active,
        String activatedAt) {

    /** 从代码定义与 DB 行组装。 */
    public static AgentEvalDefinitionVO of(EvalDefinitions.Spec spec, AgentEvalDefinition row) {
        String status = row != null ? row.getStatus() : (spec.active() ? "ACTIVE" : "DRAFT");
        return new AgentEvalDefinitionVO(
                spec.id(), spec.family(), spec.definitionKey(), spec.version(),
                new java.util.ArrayList<>(spec.scenarioScope()),
                new java.util.ArrayList<>(spec.metricSchema()), spec.rubric(),
                status, "ACTIVE".equals(status),
                row != null && row.getActivatedAt() != null
                        ? row.getActivatedAt().toString() : null);
    }
}
