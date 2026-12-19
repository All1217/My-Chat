package com.mychat.service.knowledge.impl;

import com.mychat.entity.po.KnowledgeBaseSettings;
import com.mychat.service.knowledge.api.KbScope;
import com.mychat.service.knowledge.api.QueryRewriteMode;
import com.mychat.service.knowledge.api.QueryRewriteResult;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.api.spi.CandidateRetriever;
import com.mychat.service.knowledge.api.spi.QueryRewriter;
import com.mychat.service.knowledge.api.spi.Reranker;
import com.mychat.service.knowledge.api.spi.RetrievalPipeline;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 默认检索流水线：校验参数 → 查询改写/Multi-Query → 候选召回 → RRF 融合 → 重排 → 最终截断。
 */
@Slf4j
@Component
public class DefaultRetrievalPipeline implements RetrievalPipeline {

    private static final double RRF_K = 60.0;

    private final CandidateRetriever candidateRetriever;
    private final Reranker reranker;
    private final QueryRewriter queryRewriter;

    /** 生产装配：注入候选召回、重排与查询改写阶段。 */
    @Autowired
    public DefaultRetrievalPipeline(CandidateRetriever candidateRetriever,
                                    Reranker reranker,
                                    QueryRewriter queryRewriter) {
        this.candidateRetriever = candidateRetriever;
        this.reranker = reranker;
        this.queryRewriter = queryRewriter;
    }

    /** 测试/兼容构造：使用不调用模型的原问题改写器。 */
    public DefaultRetrievalPipeline(CandidateRetriever candidateRetriever, Reranker reranker) {
        this(candidateRetriever, reranker, new NoopQueryRewriter());
    }

    /** 执行一次检索：支持 off / rewrite / multi_query，模式与数量快照写入结果。 */
    @Override
    public RetrievalResult retrieve(RetrievalRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("检索请求不能为空");
        }
        if (!StringUtils.hasText(request.getKbId())) {
            throw new IllegalArgumentException("必须绑定知识库");
        }
        if (!StringUtils.hasText(request.getQuery())) {
            throw new IllegalArgumentException("query 不能为空");
        }
        if (request.getScope() != null && request.getScope() != KbScope.VECTOR) {
            throw new IllegalArgumentException("暂不支持检索范围: " + request.getScope().wireValue());
        }
        String strategy = StringUtils.hasText(request.getStrategyId())
                ? request.getStrategyId().trim()
                : RetrievalRequest.DEFAULT_STRATEGY;
        if (!RetrievalRequest.DEFAULT_STRATEGY.equalsIgnoreCase(strategy)) {
            throw new IllegalArgumentException("暂不支持检索策略: " + strategy);
        }
        Map<String, Object> filters = request.getMetadataFilters();
        if (filters != null && !filters.isEmpty()) {
            throw new IllegalArgumentException("暂不支持 metadata 过滤");
        }
        QueryRewriteMode mode = QueryRewriteMode.fromNullable(request.getQueryMode());
        if (mode == null) {
            mode = QueryRewriteMode.OFF;
        }
        int count = request.getMultiQueryCount() == null
                ? KnowledgeBaseSettings.DEFAULT_MULTI_QUERY_COUNT : request.getMultiQueryCount();
        if (count < KnowledgeBaseSettings.MIN_MULTI_QUERY_COUNT
                || count > KnowledgeBaseSettings.MAX_MULTI_QUERY_COUNT) {
            throw new IllegalArgumentException("multiQueryCount 须在 "
                    + KnowledgeBaseSettings.MIN_MULTI_QUERY_COUNT + "–"
                    + KnowledgeBaseSettings.MAX_MULTI_QUERY_COUNT + " 之间");
        }
        QueryRewriteResult expansion = expand(request, mode, count);
        List<String> effectiveQueries = normalizeQueries(expansion.queries(), request.getQuery(), mode, count);
        boolean fallback = expansion.fallback() || effectiveQueries.isEmpty();
        if (effectiveQueries.isEmpty()) {
            effectiveQueries = List.of(request.getQuery().trim());
        }
        // 各路独立召回，候选数仍受 topK/阈值约束
        List<List<RetrievalHit>> candidatesByQuery = new ArrayList<>(effectiveQueries.size());
        for (String query : effectiveQueries) {
            RetrievalRequest subRequest = copyRequest(request, query, mode, count);
            List<RetrievalHit> hits = candidateRetriever.retrieve(subRequest);
            candidatesByQuery.add(hits == null ? List.of() : hits);
        }
        int topK = KnowledgeBaseSettings.topKOrDefault(request.getTopK());
        List<RetrievalHit> candidates;
        if (effectiveQueries.size() == 1) {
            candidates = copyHits(candidatesByQuery.get(0));
        } else {
            candidates = fuse(candidatesByQuery, topK);
        }
        List<RetrievalHit> reranked = reranker.rerank(request, candidates);
        List<RetrievalHit> finalHits = finalizeHits(reranked, topK);
        RetrievalResult result = new RetrievalResult();
        result.setKbId(request.getKbId());
        result.setCatalogUsed(false);
        result.setChunkHits(finalHits.size());
        result.setHits(new ArrayList<>(finalHits));
        result.setQueryMode(mode.wireValue());
        result.setMultiQueryCount(count);
        result.setEffectiveQueries(new ArrayList<>(effectiveQueries));
        result.setRewriteFallback(fallback);
        return result;
    }

    /** off 直接原问题；否则调用改写器，异常/空结果降级原问题。 */
    private QueryRewriteResult expand(RetrievalRequest request, QueryRewriteMode mode, int count) {
        if (mode == QueryRewriteMode.OFF) {
            return new QueryRewriteResult(mode.wireValue(), List.of(request.getQuery().trim()), false, null);
        }
        RetrievalRequest normalized = copyRequest(request, request.getQuery().trim(), mode, count);
        try {
            QueryRewriteResult result = queryRewriter.rewrite(normalized);
            if (result != null) {
                return result;
            }
            log.warn("查询改写返回空结果，回退原问题 mode={}", mode.wireValue());
            return new QueryRewriteResult(mode.wireValue(), List.of(request.getQuery().trim()), true, "改写结果为空");
        } catch (Exception exception) {
            log.warn("查询改写异常，回退原问题 mode={} error={}", mode.wireValue(), exception.getMessage());
            return new QueryRewriteResult(mode.wireValue(), List.of(request.getQuery().trim()),
                    true, exception.getMessage());
        }
    }

    /** 清洗有效查询：去空白、截断、忽略大小写去重，并按模式限制查询数。 */
    private List<String> normalizeQueries(List<String> queries, String originalQuery,
                                          QueryRewriteMode mode, int count) {
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        int limit = mode == QueryRewriteMode.MULTI_QUERY ? count + 1 : 1;
        if (queries != null) {
            for (String raw : queries) {
                if (!StringUtils.hasText(raw)) {
                    continue;
                }
                String query = raw.trim();
                if (query.length() > 1000) {
                    query = query.substring(0, 1000).trim();
                }
                String key = query.toLowerCase(Locale.ROOT);
                if (seen.add(key)) {
                    out.add(query);
                }
                if (out.size() >= limit) {
                    break;
                }
            }
        }
        if (out.isEmpty() && StringUtils.hasText(originalQuery)) {
            out.add(originalQuery.trim());
        }
        return out;
    }

    /** 复制检索请求并替换本次查询与查询优化参数。 */
    private RetrievalRequest copyRequest(RetrievalRequest source, String query,
                                         QueryRewriteMode mode, int count) {
        RetrievalRequest request = new RetrievalRequest();
        request.setKbId(source.getKbId());
        request.setQuery(query);
        request.setTopK(source.getTopK());
        request.setSimilarityThreshold(source.getSimilarityThreshold());
        request.setScope(source.getScope());
        request.setMetadataFilters(source.getMetadataFilters());
        request.setStrategyId(source.getStrategyId());
        request.setQueryMode(mode.wireValue());
        request.setMultiQueryCount(count);
        return request;
    }

    /**
     * Multi-Query 融合：按 chunkId 去重，RRF 排序，tie-break 为最大原始相似度与首次出现顺序。
     */
    private List<RetrievalHit> fuse(List<List<RetrievalHit>> lists, int topK) {
        Map<String, FusedHit> fused = new LinkedHashMap<>();
        int firstOrder = 0;
        for (int queryIndex = 0; queryIndex < lists.size(); queryIndex++) {
            List<RetrievalHit> list = lists.get(queryIndex);
            for (int i = 0; i < list.size(); i++) {
                RetrievalHit hit = list.get(i);
                if (hit == null) {
                    continue;
                }
                String key = hitKey(hit, queryIndex, i);
                double rrf = 1.0 / (RRF_K + (i + 1));
                FusedHit entry = fused.get(key);
                if (entry == null) {
                    entry = new FusedHit(copyHit(hit), rrf, hit.getScore(), firstOrder++);
                    fused.put(key, entry);
                } else {
                    entry.rrf += rrf;
                    if (hit.getScore() != null
                            && (entry.bestScore == null || hit.getScore() > entry.bestScore)) {
                        entry.bestScore = hit.getScore();
                        entry.bestHit = copyHit(hit);
                    }
                }
            }
        }
        List<FusedHit> sorted = new ArrayList<>(fused.values());
        sorted.sort(Comparator
                .comparingDouble((FusedHit item) -> item.rrf).reversed()
                .thenComparing(item -> item.bestScore,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparingInt(item -> item.firstOrder));
        List<RetrievalHit> out = new ArrayList<>();
        for (int i = 0; i < sorted.size() && i < topK; i++) {
            FusedHit item = sorted.get(i);
            RetrievalHit hit = copyHit(item.bestHit);
            hit.setScore(item.bestScore);
            hit.setFusionScore(item.rrf);
            hit.setRank(i + 1);
            out.add(hit);
        }
        return out;
    }

    /** 去重键：优先 chunkId，缺失时用 documentId#text 兜底。 */
    private static String hitKey(RetrievalHit hit, int queryIndex, int index) {
        if (StringUtils.hasText(hit.getChunkId())) {
            return "chunk:" + hit.getChunkId();
        }
        String docId = hit.getDocumentId() == null ? "" : hit.getDocumentId();
        String text = hit.getText() == null ? "" : hit.getText();
        if (!docId.isEmpty() || !text.isEmpty()) {
            return "doc:" + docId + "#" + text;
        }
        return "unknown:" + queryIndex + ":" + index;
    }

    /** 复制命中列表，避免后续排名/融合污染候选对象。 */
    private static List<RetrievalHit> copyHits(List<RetrievalHit> hits) {
        List<RetrievalHit> out = new ArrayList<>();
        if (hits != null) {
            for (RetrievalHit hit : hits) {
                if (hit != null) {
                    out.add(copyHit(hit));
                }
            }
        }
        return out;
    }

    /** 复制单条命中的全部业务字段。 */
    private static RetrievalHit copyHit(RetrievalHit source) {
        RetrievalHit hit = new RetrievalHit();
        hit.setText(source.getText());
        hit.setScore(source.getScore());
        hit.setFilename(source.getFilename());
        hit.setDocumentId(source.getDocumentId());
        hit.setKbId(source.getKbId());
        hit.setChunkId(source.getChunkId());
        hit.setParentId(source.getParentId());
        hit.setSummary(source.getSummary());
        hit.setKind(source.getKind());
        hit.setRank(source.getRank());
        hit.setFusionScore(source.getFusionScore());
        return hit;
    }

    /** 重排后重新编号排名并按 topK 截断。 */
    private static List<RetrievalHit> finalizeHits(List<RetrievalHit> hits, int topK) {
        List<RetrievalHit> out = new ArrayList<>();
        if (hits == null) {
            return out;
        }
        for (RetrievalHit hit : hits) {
            if (hit == null) {
                continue;
            }
            hit.setRank(out.size() + 1);
            out.add(hit);
            if (out.size() >= topK) {
                break;
            }
        }
        return out;
    }

    /** RRF 融合中间项。 */
    private static final class FusedHit {
        private RetrievalHit bestHit;
        private double rrf;
        private Double bestScore;
        private final int firstOrder;

        private FusedHit(RetrievalHit bestHit, double rrf, Double bestScore, int firstOrder) {
            this.bestHit = bestHit;
            this.rrf = rrf;
            this.bestScore = bestScore;
            this.firstOrder = firstOrder;
        }
    }
}
