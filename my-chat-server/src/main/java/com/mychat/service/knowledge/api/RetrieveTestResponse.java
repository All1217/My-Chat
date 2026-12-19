package com.mychat.service.knowledge.api;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 召回测试结果：实际使用的检索参数与命中片段。
 */
@Data
public class RetrieveTestResponse {

    /** 知识库 ID。 */
    private String kbId;

    /** 本次实际 topK。 */
    private int topK;

    /** 本次实际相似度阈值。 */
    private double similarityThreshold;

    /** 命中片段，顺序与向量检索结果一致。 */
    private List<RetrievalHit> hits = new ArrayList<>();

    /** 本次实际使用的查询模式。 */
    private String queryMode;

    /** 本次生效的 Multi-Query 变体数。 */
    private int multiQueryCount;

    /** 本次实际执行的检索查询列表。 */
    private List<String> effectiveQueries = new ArrayList<>();

    /** 查询改写失败回退原问题时为 true。 */
    private boolean rewriteFallback;
}
