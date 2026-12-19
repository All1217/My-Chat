package com.mychat.entity.po;

import com.mychat.service.knowledge.api.QueryRewriteMode;

/**
 * 知识库切分/检索参数的默认值与范围校验（入库切分与问答检索共用）。
 */
public final class KnowledgeBaseSettings {

    public static final int DEFAULT_CHUNK_SIZE = 800;
    public static final int DEFAULT_CHUNK_OVERLAP = 0;
    public static final int DEFAULT_TOP_K = 5;
    public static final double DEFAULT_SIMILARITY_THRESHOLD = 0.5;
    public static final String DEFAULT_QUERY_MODE = QueryRewriteMode.REWRITE.wireValue();
    public static final int DEFAULT_MULTI_QUERY_COUNT = 3;
    public static final boolean DEFAULT_HYBRID_ENABLED = true;
    public static final String DEFAULT_HYBRID_FUSION = "weighted_rrf";
    public static final double DEFAULT_HYBRID_VECTOR_WEIGHT = 0.5;
    public static final double DEFAULT_HYBRID_KEYWORD_WEIGHT = 0.5;
    public static final int DEFAULT_HYBRID_RRF_K = 60;
    public static final int DEFAULT_HYBRID_VECTOR_TOP_K = 10;
    public static final int DEFAULT_HYBRID_KEYWORD_TOP_K = 10;
    public static final double DEFAULT_HYBRID_KEYWORD_MIN_MATCH = 0.2;
    public static final boolean DEFAULT_RERANK_ENABLED = false;
    public static final int DEFAULT_RERANK_CANDIDATE_TOP_K = 20;
    public static final double DEFAULT_RERANK_SCORE_THRESHOLD = 0.0;
    public static final String DEFAULT_PARSE_MODE = "structured";
    public static final String DEFAULT_CHUNK_STRATEGY = "structure";
    public static final boolean DEFAULT_LLM_DOCUMENT_ENABLED = false;
    public static final String DEFAULT_LLM_CHUNK_MODE = "summary";
    public static final int MAX_LLM_PROMPT_CHARS = 2000;

    public static final int MIN_CHUNK_SIZE = 64;
    public static final int MAX_CHUNK_SIZE = 4000;
    public static final int MIN_TOP_K = 1;
    public static final int MAX_TOP_K = 20;
    public static final int MIN_MULTI_QUERY_COUNT = 1;
    public static final int MAX_MULTI_QUERY_COUNT = 5;
    public static final int MIN_HYBRID_RRF_K = 1;
    public static final int MAX_HYBRID_RRF_K = 100;
    public static final int MIN_HYBRID_CANDIDATE_TOP_K = 1;
    public static final int MAX_HYBRID_CANDIDATE_TOP_K = 50;
    public static final int MIN_RERANK_CANDIDATE_TOP_K = 1;
    public static final int MAX_RERANK_CANDIDATE_TOP_K = 50;

    private KnowledgeBaseSettings() {
    }

    /** 缺省补齐四项，避免 INSERT NULL 盖掉数据库 DEFAULT。 */
    public static void applyDefaults(KnowledgeBase kb) {
        if (kb.getChunkSize() == null) {
            kb.setChunkSize(DEFAULT_CHUNK_SIZE);
        }
        if (kb.getChunkOverlap() == null) {
            kb.setChunkOverlap(DEFAULT_CHUNK_OVERLAP);
        }
        if (kb.getTopK() == null) {
            kb.setTopK(DEFAULT_TOP_K);
        }
        if (kb.getSimilarityThreshold() == null) {
            kb.setSimilarityThreshold(DEFAULT_SIMILARITY_THRESHOLD);
        }
        if (kb.getQueryMode() == null) {
            kb.setQueryMode(DEFAULT_QUERY_MODE);
        }
        if (kb.getMultiQueryCount() == null) {
            kb.setMultiQueryCount(DEFAULT_MULTI_QUERY_COUNT);
        }
        if (kb.getHybridEnabled() == null) {
            kb.setHybridEnabled(DEFAULT_HYBRID_ENABLED);
        }
        if (kb.getHybridFusion() == null) {
            kb.setHybridFusion(DEFAULT_HYBRID_FUSION);
        }
        if (kb.getHybridVectorWeight() == null) {
            kb.setHybridVectorWeight(DEFAULT_HYBRID_VECTOR_WEIGHT);
        }
        if (kb.getHybridKeywordWeight() == null) {
            kb.setHybridKeywordWeight(DEFAULT_HYBRID_KEYWORD_WEIGHT);
        }
        if (kb.getHybridRrfK() == null) {
            kb.setHybridRrfK(DEFAULT_HYBRID_RRF_K);
        }
        if (kb.getHybridVectorTopK() == null) {
            kb.setHybridVectorTopK(DEFAULT_HYBRID_VECTOR_TOP_K);
        }
        if (kb.getHybridKeywordTopK() == null) {
            kb.setHybridKeywordTopK(DEFAULT_HYBRID_KEYWORD_TOP_K);
        }
        if (kb.getHybridKeywordMinMatch() == null) {
            kb.setHybridKeywordMinMatch(DEFAULT_HYBRID_KEYWORD_MIN_MATCH);
        }
        if (kb.getRerankEnabled() == null) {
            kb.setRerankEnabled(DEFAULT_RERANK_ENABLED);
        }
        if (kb.getRerankCandidateTopK() == null) {
            kb.setRerankCandidateTopK(DEFAULT_RERANK_CANDIDATE_TOP_K);
        }
        if (kb.getRerankScoreThreshold() == null) {
            kb.setRerankScoreThreshold(DEFAULT_RERANK_SCORE_THRESHOLD);
        }
        if (kb.getParseMode() == null || kb.getParseMode().isBlank()) {
            kb.setParseMode(DEFAULT_PARSE_MODE);
        }
        if (kb.getChunkStrategy() == null || kb.getChunkStrategy().isBlank()) {
            kb.setChunkStrategy(DEFAULT_CHUNK_STRATEGY);
        }
        if (kb.getLlmDocumentEnabled() == null) {
            kb.setLlmDocumentEnabled(DEFAULT_LLM_DOCUMENT_ENABLED);
        }
        if (kb.getLlmChunkMode() == null || kb.getLlmChunkMode().isBlank()) {
            kb.setLlmChunkMode(DEFAULT_LLM_CHUNK_MODE);
        }
    }

    public static int chunkSizeOrDefault(Integer value) {
        return value == null ? DEFAULT_CHUNK_SIZE : value;
    }

    public static int chunkOverlapOrDefault(Integer value) {
        return value == null ? DEFAULT_CHUNK_OVERLAP : value;
    }

    public static int topKOrDefault(Integer value) {
        return value == null ? DEFAULT_TOP_K : value;
    }

    public static double thresholdOrDefault(Double value) {
        return value == null ? DEFAULT_SIMILARITY_THRESHOLD : value;
    }

    public static String queryModeOrDefault(String value) {
        return value == null || value.isBlank() ? DEFAULT_QUERY_MODE : value.trim();
    }

    public static int multiQueryCountOrDefault(Integer value) {
        return value == null ? DEFAULT_MULTI_QUERY_COUNT : value;
    }

    public static boolean hybridEnabledOrDefault(Boolean value) {
        return value == null ? DEFAULT_HYBRID_ENABLED : value;
    }

    public static String normalizeHybridFusion(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT_HYBRID_FUSION;
        }
        String normalized = value.trim().toLowerCase(java.util.Locale.ROOT);
        if (!DEFAULT_HYBRID_FUSION.equals(normalized) && !"rrf".equals(normalized)) {
            throw new IllegalArgumentException("不支持的融合方式: " + value.trim());
        }
        return normalized;
    }

    public static double hybridVectorWeightOrDefault(Double value) {
        return value == null ? DEFAULT_HYBRID_VECTOR_WEIGHT : value;
    }

    public static double hybridKeywordWeightOrDefault(Double value) {
        return value == null ? DEFAULT_HYBRID_KEYWORD_WEIGHT : value;
    }

    public static int hybridRrfKOrDefault(Integer value) {
        return value == null ? DEFAULT_HYBRID_RRF_K : value;
    }

    public static int hybridVectorTopKOrDefault(Integer value) {
        return value == null ? DEFAULT_HYBRID_VECTOR_TOP_K : value;
    }

    public static int hybridKeywordTopKOrDefault(Integer value) {
        return value == null ? DEFAULT_HYBRID_KEYWORD_TOP_K : value;
    }

    public static double hybridKeywordMinMatchOrDefault(Double value) {
        return value == null ? DEFAULT_HYBRID_KEYWORD_MIN_MATCH : value;
    }

    public static boolean rerankEnabledOrDefault(Boolean value) {
        return value == null ? DEFAULT_RERANK_ENABLED : value;
    }

    public static int rerankCandidateTopKOrDefault(Integer value) {
        return value == null ? DEFAULT_RERANK_CANDIDATE_TOP_K : value;
    }

    public static double rerankScoreThresholdOrDefault(Double value) {
        return value == null ? DEFAULT_RERANK_SCORE_THRESHOLD : value;
    }

    /** 校验精排参数：候选池 1–50，分数阈值 0–1。 */
    public static void validateRerankOptions(int candidateTopK, double scoreThreshold) {
        if (candidateTopK < MIN_RERANK_CANDIDATE_TOP_K || candidateTopK > MAX_RERANK_CANDIDATE_TOP_K) {
            throw new IllegalArgumentException(
                    "rerankCandidateTopK 须在 " + MIN_RERANK_CANDIDATE_TOP_K
                            + "–" + MAX_RERANK_CANDIDATE_TOP_K + " 之间");
        }
        if (scoreThreshold < 0 || scoreThreshold > 1) {
            throw new IllegalArgumentException("rerankScoreThreshold 须在 0–1 之间");
        }
    }

    /** 校验混合检索参数并返回规范化融合方式。 */
    public static String validateHybridOptions(String fusion, double vectorWeight, double keywordWeight,
                                               int rrfK, int vectorTopK, int keywordTopK,
                                               double keywordMinMatch) {
        String normalizedFusion = normalizeHybridFusion(fusion);
        if (vectorWeight < 0 || vectorWeight > 1) {
            throw new IllegalArgumentException("hybridVectorWeight 须在 0–1 之间");
        }
        if (keywordWeight < 0 || keywordWeight > 1) {
            throw new IllegalArgumentException("hybridKeywordWeight 须在 0–1 之间");
        }
        if (vectorWeight + keywordWeight <= 0) {
            throw new IllegalArgumentException("hybridVectorWeight 与 hybridKeywordWeight 不能同时为 0");
        }
        if (rrfK < MIN_HYBRID_RRF_K || rrfK > MAX_HYBRID_RRF_K) {
            throw new IllegalArgumentException(
                    "hybridRrfK 须在 " + MIN_HYBRID_RRF_K + "–" + MAX_HYBRID_RRF_K + " 之间");
        }
        if (vectorTopK < MIN_HYBRID_CANDIDATE_TOP_K || vectorTopK > MAX_HYBRID_CANDIDATE_TOP_K) {
            throw new IllegalArgumentException(
                    "hybridVectorTopK 须在 " + MIN_HYBRID_CANDIDATE_TOP_K
                            + "–" + MAX_HYBRID_CANDIDATE_TOP_K + " 之间");
        }
        if (keywordTopK < MIN_HYBRID_CANDIDATE_TOP_K || keywordTopK > MAX_HYBRID_CANDIDATE_TOP_K) {
            throw new IllegalArgumentException(
                    "hybridKeywordTopK 须在 " + MIN_HYBRID_CANDIDATE_TOP_K
                            + "–" + MAX_HYBRID_CANDIDATE_TOP_K + " 之间");
        }
        if (keywordMinMatch < 0 || keywordMinMatch > 1) {
            throw new IllegalArgumentException("hybridKeywordMinMatch 须在 0–1 之间");
        }
        return normalizedFusion;
    }

    /** 校验查询模式与 Multi-Query 变体数，返回规范化后的模式。 */
    public static QueryRewriteMode validateQueryOptions(String queryMode, int multiQueryCount) {
        QueryRewriteMode mode = QueryRewriteMode.parse(
                queryMode == null || queryMode.isBlank() ? DEFAULT_QUERY_MODE : queryMode);
        if (multiQueryCount < MIN_MULTI_QUERY_COUNT || multiQueryCount > MAX_MULTI_QUERY_COUNT) {
            throw new IllegalArgumentException(
                    "multiQueryCount 须在 " + MIN_MULTI_QUERY_COUNT + "–" + MAX_MULTI_QUERY_COUNT + " 之间");
        }
        return mode;
    }

    /** 校验四项参数；不合法抛 {@link IllegalArgumentException}。 */
    public static void validate(int chunkSize, int chunkOverlap, int topK, double similarityThreshold) {
        if (chunkSize < MIN_CHUNK_SIZE || chunkSize > MAX_CHUNK_SIZE) {
            throw new IllegalArgumentException(
                    "chunkSize 须在 " + MIN_CHUNK_SIZE + "–" + MAX_CHUNK_SIZE + " 之间");
        }
        if (chunkOverlap < 0 || chunkOverlap >= chunkSize) {
            throw new IllegalArgumentException("chunkOverlap 须 ≥ 0 且小于 chunkSize");
        }
        if (topK < MIN_TOP_K || topK > MAX_TOP_K) {
            throw new IllegalArgumentException("topK 须在 " + MIN_TOP_K + "–" + MAX_TOP_K + " 之间");
        }
        if (similarityThreshold < 0.0 || similarityThreshold > 1.0) {
            throw new IllegalArgumentException("similarityThreshold 须在 0–1 之间");
        }
    }

    /** 对实体上的四字段做校验（先补默认再验）。 */
    public static void validate(KnowledgeBase kb) {
        applyDefaults(kb);
        validate(kb.getChunkSize(), kb.getChunkOverlap(), kb.getTopK(), kb.getSimilarityThreshold());
        QueryRewriteMode mode = validateQueryOptions(kb.getQueryMode(), kb.getMultiQueryCount());
        // 写库前规范化，避免大小写/空白触发数据库 CHECK 约束
        kb.setQueryMode(mode.wireValue());
        kb.setHybridFusion(validateHybridOptions(
                kb.getHybridFusion(), kb.getHybridVectorWeight(), kb.getHybridKeywordWeight(),
                kb.getHybridRrfK(), kb.getHybridVectorTopK(), kb.getHybridKeywordTopK(),
                kb.getHybridKeywordMinMatch()));
        validateRerankOptions(kb.getRerankCandidateTopK(), kb.getRerankScoreThreshold());
        validateProcessingOptions(kb);
    }

    /** 校验文档处理策略：枚举合法、提示词长度受限。 */
    public static void validateProcessingOptions(KnowledgeBase kb) {
        com.mychat.document.api.ParseMode.fromCode(kb.getParseMode());
        com.mychat.document.api.ChunkStrategy.fromCode(kb.getChunkStrategy());
        com.mychat.document.api.LlmChunkMode.fromCode(kb.getLlmChunkMode());
        if (kb.getLlmPrompt() != null && kb.getLlmPrompt().length() > MAX_LLM_PROMPT_CHARS) {
            throw new IllegalArgumentException("llmPrompt 长度不能超过 " + MAX_LLM_PROMPT_CHARS + " 字符");
        }
    }
}
