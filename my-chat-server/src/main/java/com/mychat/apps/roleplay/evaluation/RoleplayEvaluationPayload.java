package com.mychat.apps.roleplay.evaluation;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.List;

/** LLM 评估 JSON 契约。 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record RoleplayEvaluationPayload(
        List<Dimension> dimensions,
        String overallComment,
        List<String> improvements,
        Double confidence,
        List<String> flags) {

    /** 单维结果。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Dimension(
            String key,
            Integer score,
            String comment,
            List<Evidence> evidence) {
    }

    /** 原句证据；messageIndex 对应 transcript 的 #序号；chunkId/filename 仅知识接地引用。 */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Evidence(
            Integer messageIndex,
            String role,
            String quote,
            String chunkId,
            String filename) {

        /** 兼容旧三维证据构造（无知识引用）。 */
        public Evidence(Integer messageIndex, String role, String quote) {
            this(messageIndex, role, quote, null, null);
        }
    }
}
