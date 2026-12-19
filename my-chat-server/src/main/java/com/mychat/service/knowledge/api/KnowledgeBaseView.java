package com.mychat.service.knowledge.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 知识库公开视图：字段与既有 HTTP 响应保持一致。
 */
@Schema(description = "知识库")
@Data
public class KnowledgeBaseView {

    private String id;
    private String name;
    private String description;
    private Integer chunkSize;
    private Integer chunkOverlap;
    private Integer topK;
    private Double similarityThreshold;
    private String queryMode;
    private Integer multiQueryCount;
    private Boolean hybridEnabled;
    private String hybridFusion;
    private Double hybridVectorWeight;
    private Double hybridKeywordWeight;
    private Integer hybridRrfK;
    private Integer hybridVectorTopK;
    private Integer hybridKeywordTopK;
    private Double hybridKeywordMinMatch;
    private Boolean rerankEnabled;
    private Integer rerankCandidateTopK;
    private Double rerankScoreThreshold;
    private String parseMode;
    private String chunkStrategy;
    private Boolean llmDocumentEnabled;
    private String llmChunkMode;
    private String llmPrompt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
