package com.mychat.apps.roleplay.entity.vo;

import com.fasterxml.jackson.annotation.JsonFormat;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/** 会话评估展示对象。 */
public record RoleplayEvaluationVO(
        String id,
        String sessionId,
        String status,
        String rubricVersion,
        BigDecimal overallScore,
        String overallComment,
        List<String> improvements,
        List<String> flags,
        String modelName,
        String errorMessage,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8") LocalDateTime finishedAt,
        List<DimensionVO> dimensions) {

    /** 单维评分与证据。 */
    public record DimensionVO(
            String key,
            String name,
            Integer score,
            String comment,
            Boolean verified,
            List<EvidenceVO> evidence) {
    }

    /** 原句证据；知识接地证据可附 chunkId/filename 与引用校验结果。 */
    public record EvidenceVO(
            Integer messageIndex,
            String role,
            String quote,
            Boolean verified,
            String chunkId,
            String filename,
            Boolean knowledgeVerified) {
    }
}
