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
}
