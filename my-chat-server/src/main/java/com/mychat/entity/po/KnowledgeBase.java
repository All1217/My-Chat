package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.*;
import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDateTime;

@Schema(description = "知识库")
@TableName(value = "knowledge_base")
@Data
public class KnowledgeBase {
    @Schema(description = "唯一标识")
    @TableId(type = IdType.INPUT)
    private String id;

    @Schema(description = "知识库名称")
    @TableField(value = "name")
    private String name;

    @Schema(description = "描述")
    @TableField(value = "description")
    private String description;

    @Schema(description = "入库切分目标 token 数")
    @TableField(value = "chunk_size")
    private Integer chunkSize = KnowledgeBaseSettings.DEFAULT_CHUNK_SIZE;

    @Schema(description = "相邻分片重叠 token 数")
    @TableField(value = "chunk_overlap")
    private Integer chunkOverlap = KnowledgeBaseSettings.DEFAULT_CHUNK_OVERLAP;

    @Schema(description = "检索返回片段上限")
    @TableField(value = "top_k")
    private Integer topK = KnowledgeBaseSettings.DEFAULT_TOP_K;

    @Schema(description = "检索相似度下限 0~1")
    @TableField(value = "similarity_threshold")
    private Double similarityThreshold = KnowledgeBaseSettings.DEFAULT_SIMILARITY_THRESHOLD;

    @Schema(description = "查询优化模式: off / rewrite / multi_query")
    @TableField(value = "query_mode")
    private String queryMode = KnowledgeBaseSettings.DEFAULT_QUERY_MODE;

    @Schema(description = "Multi-Query 生成变体数 1~5")
    @TableField(value = "multi_query_count")
    private Integer multiQueryCount = KnowledgeBaseSettings.DEFAULT_MULTI_QUERY_COUNT;

    @Schema(description = "是否启用混合检索（关键词 + 向量）")
    @TableField(value = "hybrid_enabled")
    private Boolean hybridEnabled = KnowledgeBaseSettings.DEFAULT_HYBRID_ENABLED;

    @Schema(description = "混合融合方式: weighted_rrf / rrf")
    @TableField(value = "hybrid_fusion")
    private String hybridFusion = KnowledgeBaseSettings.DEFAULT_HYBRID_FUSION;

    @Schema(description = "混合检索向量权重 0~1")
    @TableField(value = "hybrid_vector_weight")
    private Double hybridVectorWeight = KnowledgeBaseSettings.DEFAULT_HYBRID_VECTOR_WEIGHT;

    @Schema(description = "混合检索关键词权重 0~1")
    @TableField(value = "hybrid_keyword_weight")
    private Double hybridKeywordWeight = KnowledgeBaseSettings.DEFAULT_HYBRID_KEYWORD_WEIGHT;

    @Schema(description = "混合检索 RRF k")
    @TableField(value = "hybrid_rrf_k")
    private Integer hybridRrfK = KnowledgeBaseSettings.DEFAULT_HYBRID_RRF_K;

    @Schema(description = "混合检索向量候选 topK")
    @TableField(value = "hybrid_vector_top_k")
    private Integer hybridVectorTopK = KnowledgeBaseSettings.DEFAULT_HYBRID_VECTOR_TOP_K;

    @Schema(description = "混合检索关键词候选 topK")
    @TableField(value = "hybrid_keyword_top_k")
    private Integer hybridKeywordTopK = KnowledgeBaseSettings.DEFAULT_HYBRID_KEYWORD_TOP_K;

    @Schema(description = "关键词最低匹配度 0~1")
    @TableField(value = "hybrid_keyword_min_match")
    private Double hybridKeywordMinMatch = KnowledgeBaseSettings.DEFAULT_HYBRID_KEYWORD_MIN_MATCH;

    @Schema(description = "是否启用精排（Rerank）")
    @TableField(value = "rerank_enabled")
    private Boolean rerankEnabled = KnowledgeBaseSettings.DEFAULT_RERANK_ENABLED;

    @Schema(description = "精排候选池 topK")
    @TableField(value = "rerank_candidate_top_k")
    private Integer rerankCandidateTopK = KnowledgeBaseSettings.DEFAULT_RERANK_CANDIDATE_TOP_K;

    @Schema(description = "精排分数阈值 0~1（0 表示不过滤）")
    @TableField(value = "rerank_score_threshold")
    private Double rerankScoreThreshold = KnowledgeBaseSettings.DEFAULT_RERANK_SCORE_THRESHOLD;

    @Schema(description = "文档解析模式 basic/structured/external")
    @TableField(value = "parse_mode")
    private String parseMode = KnowledgeBaseSettings.DEFAULT_PARSE_MODE;

    @Schema(description = "切分策略 token/structure")
    @TableField(value = "chunk_strategy")
    private String chunkStrategy = KnowledgeBaseSettings.DEFAULT_CHUNK_STRATEGY;

    @Schema(description = "是否启用文档级 LLM 增强")
    @TableField(value = "llm_document_enabled")
    private Boolean llmDocumentEnabled = KnowledgeBaseSettings.DEFAULT_LLM_DOCUMENT_ENABLED;

    @Schema(description = "逐块 LLM 增强模式 off/summary/contextual/summary_contextual")
    @TableField(value = "llm_chunk_mode")
    private String llmChunkMode = KnowledgeBaseSettings.DEFAULT_LLM_CHUNK_MODE;

    @Schema(description = "业务场景 LLM 增强提示词")
    @TableField(value = "llm_prompt")
    private String llmPrompt;

    @Schema(description = "创建时间")
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @Schema(description = "更新时间")
    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
