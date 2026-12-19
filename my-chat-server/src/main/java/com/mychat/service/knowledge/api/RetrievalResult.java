package com.mychat.service.knowledge.api;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 结构化检索结果：供评估、召回测试与上下文装配共用。
 */
@Data
public class RetrievalResult {

    /** 命中的知识库 ID。 */
    private String kbId;

    /** 是否走了文档目录兜底。 */
    private boolean catalogUsed;

    /** 向量命中条数（目录路径为 0）。 */
    private int chunkHits;

    /** 结构化命中列表。 */
    private List<RetrievalHit> hits = new ArrayList<>();

    /** 本次实际使用的查询模式（off/rewrite/multi_query）。 */
    private String queryMode;

    /** 本次生效的 Multi-Query 变体数。 */
    private int multiQueryCount;

    /** 本次实际执行的检索查询列表。 */
    private List<String> effectiveQueries = new ArrayList<>();

    /** Query 改写失败回退原问题时为 true。 */
    private boolean rewriteFallback;

    /** 本次实际使用的混合检索开关。 */
    private boolean hybridEnabled;

    /** 本次生效的融合方式。 */
    private String hybridFusion;

    /** 本次生效的向量权重。 */
    private double hybridVectorWeight;

    /** 本次生效的关键词权重。 */
    private double hybridKeywordWeight;

    /** 本次生效的 RRF k。 */
    private int hybridRrfK;

    /** 本次生效的向量候选 topK。 */
    private int hybridVectorTopK;

    /** 本次生效的关键词候选 topK。 */
    private int hybridKeywordTopK;

    /** 本次生效的关键词最低匹配度。 */
    private double hybridKeywordMinMatch;

    /** 关键词路异常回退纯向量时为 true。 */
    private boolean keywordFallback;

    /** 实际执行成功的检索通道（vector / keyword）。 */
    private List<String> retrievalChannels = new ArrayList<>();

    /** 本次生效的精排配置与回退标记。 */
    private boolean rerankEnabled;
    private int rerankCandidateTopK;
    private double rerankScoreThreshold;
    private String rerankModel;
    private boolean rerankFallback;
}
