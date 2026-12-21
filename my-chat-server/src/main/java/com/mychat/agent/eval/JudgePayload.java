package com.mychat.agent.eval;

import java.util.List;

/** LLM judge 的结构化输出载荷（经 StructuredOutputRepairService 修复一次）。 */
public record JudgePayload(
        String verdict,
        List<JudgeDimension> dimensions,
        List<String> flags,
        String summary,
        Double confidence) {

    /** 单个维度评分与证据。 */
    public record JudgeDimension(
            String key,
            Integer score,
            String comment,
            List<JudgeEvidence> evidence) {
    }

    /** 证据条目：quote 必须能在目标材料中找到；chunkId/filename/stepId 可选。 */
    public record JudgeEvidence(
            String quote,
            String stepId,
            String chunkId,
            String filename) {
    }
}
