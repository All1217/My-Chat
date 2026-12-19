package com.mychat.service.knowledge.api;

import lombok.Data;

import java.util.Map;

/**
 * 知识库结构化检索请求：承载当前单库向量检索参数，并预留场景过滤与策略扩展字段。
 */
@Data
public class RetrievalRequest {

    /** 当前唯一支持的内置检索策略。 */
    public static final String DEFAULT_STRATEGY = "vector";

    /** 知识库 ID。 */
    private String kbId;

    /** 检索问题。 */
    private String query;

    /** 返回条数；为空时使用知识库或平台默认值。 */
    private Integer topK;

    /** 相似度阈值；为空时使用知识库或平台默认值。 */
    private Double similarityThreshold;

    /** 检索范围：目录或向量。 */
    private KbScope scope = KbScope.VECTOR;

    /** 预留的 metadata 过滤条件；当前仅支持空 Map。 */
    private Map<String, Object> metadataFilters;

    /** 检索策略 ID；当前仅支持 vector。 */
    private String strategyId = DEFAULT_STRATEGY;

    /** 查询优化模式：off / rewrite / multi_query；为空时由服务层按知识库配置填充，流水线直接调用视为 off。 */
    private String queryMode;

    /** Multi-Query 变体数 1~5；为空时使用默认值 3。 */
    private Integer multiQueryCount;

    /** 是否启用混合检索；为空时由服务层按知识库配置填充，流水线直调视为 false。 */
    private Boolean hybridEnabled;

    /** 融合方式：weighted_rrf / rrf。 */
    private String hybridFusion;

    /** 混合检索向量权重 0~1。 */
    private Double hybridVectorWeight;

    /** 混合检索关键词权重 0~1。 */
    private Double hybridKeywordWeight;

    /** 混合检索 RRF k。 */
    private Integer hybridRrfK;

    /** 混合检索向量候选 topK。 */
    private Integer hybridVectorTopK;

    /** 混合检索关键词候选 topK。 */
    private Integer hybridKeywordTopK;

    /** 关键词最低匹配度 0~1。 */
    private Double hybridKeywordMinMatch;

    /** 是否启用精排；为空时由服务层按知识库配置填充，流水线直调视为 false。 */
    private Boolean rerankEnabled;

    /** 精排候选池 topK 1~50；为空时使用默认 20。 */
    private Integer rerankCandidateTopK;

    /** 精排分数阈值 0~1（0 表示不过滤）；为空时使用默认 0。 */
    private Double rerankScoreThreshold;
}
