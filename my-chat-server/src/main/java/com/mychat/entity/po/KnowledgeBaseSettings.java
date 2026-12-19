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

    public static final int MIN_CHUNK_SIZE = 64;
    public static final int MAX_CHUNK_SIZE = 4000;
    public static final int MIN_TOP_K = 1;
    public static final int MAX_TOP_K = 20;
    public static final int MIN_MULTI_QUERY_COUNT = 1;
    public static final int MAX_MULTI_QUERY_COUNT = 5;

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
    }
}
