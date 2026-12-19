package com.mychat.service.knowledge.api;

import lombok.Data;

/**
 * 更新知识库名称、描述与切分/检索参数。
 */
@Data
public class UpdateKnowledgeBaseCommand {

    /** 知识库 ID（必填） */
    private String id;

    /** 名称；不传则保持原值 */
    private String name;

    /** 描述；不传则保持原值 */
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
}
