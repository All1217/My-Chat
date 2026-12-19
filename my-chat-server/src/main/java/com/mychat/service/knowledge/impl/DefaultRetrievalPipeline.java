package com.mychat.service.knowledge.impl;

import com.mychat.entity.po.KnowledgeBaseSettings;
import com.mychat.service.knowledge.api.KbScope;
import com.mychat.service.knowledge.api.QueryRewriteMode;
import com.mychat.service.knowledge.api.QueryRewriteResult;
import com.mychat.service.knowledge.api.RerankResult;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.api.spi.CandidateRetriever;
import com.mychat.service.knowledge.api.spi.KeywordRetriever;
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
 * 默认检索流水线：参数校验 → Query 改写/Multi-Query → 向量/关键词候选召回 → RRF 融合 → 重排 → 最终截断。
 */
@Slf4j
@Component
public class DefaultRetrievalPipeline implements RetrievalPipeline {

    private static final double LEGACY_RRF_K = 60.0;
    private static final String CHANNEL_VECTOR = "vector";
    private static final String CHANNEL_KEYWORD = "keyword";

    private final CandidateRetriever candidateRetriever;
    private final KeywordRetriever keywordRetriever;
    private final Reranker reranker;
    private final QueryRewriter queryRewriter;

    /** 生产装配：注入向量召回、关键词召回、重排与查询改写阶段。 */
    @Autowired
    public DefaultRetrievalPipeline(CandidateRetriever candidateRetriever,
                                    KeywordRetriever keywordRetriever,
                                    Reranker reranker,
                                    QueryRewriter queryRewriter) {
        this.candidateRetriever = candidateRetriever;
        this.keywordRetriever = keywordRetriever;
        this.reranker = reranker;
        this.queryRewriter = queryRewriter;
    }

    /** 兼容构造：不启用关键词召回（等价纯向量）。 */
    public DefaultRetrievalPipeline(CandidateRetriever candidateRetriever,
                                    Reranker reranker,
                                    QueryRewriter queryRewriter) {
        this(candidateRetriever, new NoopKeywordRetriever(), reranker, queryRewriter);
    }

    /** 测试/兼容构造：使用不调用模型的原问题改写器与空关键词召回器。 */
    public DefaultRetrievalPipeline(CandidateRetriever candidateRetriever, Reranker reranker) {
        this(candidateRetriever, new NoopKeywordRetriever(), reranker, new NoopQueryRewriter());
    }

    /** 执行一次检索：支持 Query 优化与混合检索开关，生效配置与回退标记写入结果。 */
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
        boolean hybridEnabled = Boolean.TRUE.equals(request.getHybridEnabled());
        String fusion = KnowledgeBaseSettings.normalizeHybridFusion(request.getHybridFusion());
        double vectorWeight = KnowledgeBaseSettings.hybridVectorWeightOrDefault(request.getHybridVectorWeight());
        double keywordWeight = KnowledgeBaseSettings.hybridKeywordWeightOrDefault(request.getHybridKeywordWeight());
        int rrfK = KnowledgeBaseSettings.hybridRrfKOrDefault(request.getHybridRrfK());
        int vectorTopK = KnowledgeBaseSettings.hybridVectorTopKOrDefault(request.getHybridVectorTopK());
        int keywordTopK = KnowledgeBaseSettings.hybridKeywordTopKOrDefault(request.getHybridKeywordTopK());
        double keywordMinMatch = KnowledgeBaseSettings.hybridKeywordMinMatchOrDefault(
                request.getHybridKeywordMinMatch());
        fusion = KnowledgeBaseSettings.validateHybridOptions(
                fusion, vectorWeight, keywordWeight, rrfK, vectorTopK, keywordTopK, keywordMinMatch);
        boolean rerankEnabled = Boolean.TRUE.equals(request.getRerankEnabled());
        int rerankCandidateTopK = KnowledgeBaseSettings.rerankCandidateTopKOrDefault(
                request.getRerankCandidateTopK());
        double rerankScoreThreshold = KnowledgeBaseSettings.rerankScoreThresholdOrDefault(
                request.getRerankScoreThreshold());
        KnowledgeBaseSettings.validateRerankOptions(rerankCandidateTopK, rerankScoreThreshold);

        QueryRewriteResult expansion = expand(request, mode, count, hybridEnabled, fusion,
                vectorWeight, keywordWeight, rrfK, vectorTopK, keywordTopK, keywordMinMatch,
                rerankEnabled, rerankCandidateTopK, rerankScoreThreshold);
        boolean fallback = expansion.fallback() || expansion.queries() == null || expansion.queries().isEmpty();
        List<String> effectiveQueries = normalizeQueries(expansion.queries(), request.getQuery(), mode, count);
        if (effectiveQueries.isEmpty()) {
            effectiveQueries = List.of(request.getQuery().trim());
            fallback = true;
        }

        // 每个有效查询分别执行向量路与（开启混合时的）关键词路
        List<List<RetrievalHit>> vectorLists = new ArrayList<>(effectiveQueries.size());
        List<List<RetrievalHit>> keywordLists = new ArrayList<>(effectiveQueries.size());
        boolean keywordFallback = false;
        for (int queryIndex = 0; queryIndex < effectiveQueries.size(); queryIndex++) {
            String query = effectiveQueries.get(queryIndex);
            RetrievalRequest subRequest = copyRequest(request, query, mode, count, hybridEnabled, fusion,
                    vectorWeight, keywordWeight, rrfK, vectorTopK, keywordTopK, keywordMinMatch,
                    rerankEnabled, rerankCandidateTopK, rerankScoreThreshold);
            List<RetrievalHit> vectorHits = candidateRetriever.retrieve(subRequest);
            vectorLists.add(normalizeChannelHits(vectorHits, CHANNEL_VECTOR));
            if (hybridEnabled && !keywordFallback) {
                try {
                    List<RetrievalHit> keywordHits = keywordRetriever.retrieve(subRequest);
                    keywordLists.add(normalizeChannelHits(keywordHits, CHANNEL_KEYWORD));
                } catch (Exception exception) {
                    keywordFallback = true;
                    keywordLists.clear();
                    log.warn("关键词召回失败，回退纯向量 kbId={} queryIndex={} error={}",
                            request.getKbId(), queryIndex, exception.getMessage());
                }
            }
        }

        int topK = KnowledgeBaseSettings.topKOrDefault(request.getTopK());
        int candidateLimit = rerankEnabled ? Math.max(topK, rerankCandidateTopK) : topK;
        List<RetrievalHit> candidates;
        if (!hybridEnabled) {
            if (effectiveQueries.size() == 1) {
                candidates = copyHits(vectorLists.get(0));
                if (candidates.size() > candidateLimit) {
                    candidates = new ArrayList<>(candidates.subList(0, candidateLimit));
                }
            } else {
                candidates = fuse(vectorLists, candidateLimit);
            }
        } else {
            candidates = fuseHybrid(vectorLists, keywordFallback ? List.of() : keywordLists,
                    fusion, vectorWeight, keywordWeight, rrfK, candidateLimit);
        }
        List<RetrievalHit> finalHits;
        String rerankModel = null;
        boolean rerankFallback = false;
        if (rerankEnabled && candidates.size() >= 2) {
            RerankResult outcome;
            try {
                outcome = reranker.rerank(request, candidates);
            } catch (Exception exception) {
                log.warn("精排调用异常，回退融合顺序 kbId={} candidates={} error={}",
                        request.getKbId(), candidates.size(), exception.getClass().getSimpleName());
                outcome = new RerankResult(copyHits(candidates), true, null, exception.getMessage());
            }
            if (outcome == null || outcome.hits() == null) {
                outcome = new RerankResult(copyHits(candidates), true, null, "精排结果为空");
            }
            rerankModel = outcome.model();
            if (outcome.fallback()) {
                rerankFallback = true;
                finalHits = finalizeHits(copyHits(candidates), topK);
            } else {
                List<RetrievalHit> reranked = new ArrayList<>();
                for (RetrievalHit hit : outcome.hits()) {
                    if (hit == null) {
                        continue;
                    }
                    if (rerankScoreThreshold > 0
                            && (hit.getRerankScore() == null || hit.getRerankScore() < rerankScoreThreshold)) {
                        continue;
                    }
                    reranked.add(hit);
                }
                finalHits = finalizeHits(reranked, topK);
            }
        } else {
            finalHits = finalizeHits(copyHits(candidates), topK);
        }

        RetrievalResult result = new RetrievalResult();
        result.setKbId(request.getKbId());
        result.setCatalogUsed(false);
        result.setChunkHits(finalHits.size());
        result.setHits(new ArrayList<>(finalHits));
        result.setQueryMode(mode.wireValue());
        result.setMultiQueryCount(count);
        result.setEffectiveQueries(new ArrayList<>(effectiveQueries));
        result.setRewriteFallback(fallback);
        result.setHybridEnabled(hybridEnabled);
        result.setHybridFusion(fusion);
        result.setHybridVectorWeight(vectorWeight);
        result.setHybridKeywordWeight(keywordWeight);
        result.setHybridRrfK(rrfK);
        result.setHybridVectorTopK(vectorTopK);
        result.setHybridKeywordTopK(keywordTopK);
        result.setHybridKeywordMinMatch(keywordMinMatch);
        result.setKeywordFallback(keywordFallback);
        result.setRetrievalChannels(hybridEnabled && !keywordFallback
                ? List.of(CHANNEL_VECTOR, CHANNEL_KEYWORD) : List.of(CHANNEL_VECTOR));
        result.setRerankEnabled(rerankEnabled);
        result.setRerankCandidateTopK(rerankCandidateTopK);
        result.setRerankScoreThreshold(rerankScoreThreshold);
        result.setRerankModel(rerankModel);
        result.setRerankFallback(rerankFallback);
        return result;
    }

    /** off 直接原问题；否则调用改写器，异常/空结果降级原问题。 */
    private QueryRewriteResult expand(RetrievalRequest request, QueryRewriteMode mode, int count,
                                      boolean hybridEnabled, String fusion, double vectorWeight,
                                      double keywordWeight, int rrfK, int vectorTopK,
                                      int keywordTopK, double keywordMinMatch,
                                      boolean rerankEnabled, int rerankCandidateTopK,
                                      double rerankScoreThreshold) {
        if (mode == QueryRewriteMode.OFF) {
            return new QueryRewriteResult(mode.wireValue(), List.of(request.getQuery().trim()), false, null);
        }
        RetrievalRequest normalized = copyRequest(request, request.getQuery().trim(), mode, count,
                hybridEnabled, fusion, vectorWeight, keywordWeight, rrfK, vectorTopK,
                keywordTopK, keywordMinMatch, rerankEnabled, rerankCandidateTopK, rerankScoreThreshold);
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

    /** 复制检索请求并替换本次查询、Query 模式与混合配置。 */
    private RetrievalRequest copyRequest(RetrievalRequest source, String query,
                                         QueryRewriteMode mode, int count,
                                         boolean hybridEnabled, String fusion,
                                         double vectorWeight, double keywordWeight, int rrfK,
                                         int vectorTopK, int keywordTopK, double keywordMinMatch,
                                         boolean rerankEnabled, int rerankCandidateTopK,
                                         double rerankScoreThreshold) {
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
        request.setHybridEnabled(hybridEnabled);
        request.setHybridFusion(fusion);
        request.setHybridVectorWeight(vectorWeight);
        request.setHybridKeywordWeight(keywordWeight);
        request.setHybridRrfK(rrfK);
        request.setHybridVectorTopK(vectorTopK);
        request.setHybridKeywordTopK(keywordTopK);
        request.setHybridKeywordMinMatch(keywordMinMatch);
        request.setRerankEnabled(rerankEnabled);
        request.setRerankCandidateTopK(rerankCandidateTopK);
        request.setRerankScoreThreshold(rerankScoreThreshold);
        return request;
    }

    /** 归一化单通道命中：补齐通道分数与来源标记，避免 mock/自定义实现缺字段。 */
    private static List<RetrievalHit> normalizeChannelHits(List<RetrievalHit> hits, String channel) {
        List<RetrievalHit> out = new ArrayList<>();
        if (hits == null) {
            return out;
        }
        for (RetrievalHit raw : hits) {
            if (raw == null) {
                continue;
            }
            RetrievalHit hit = copyHit(raw);
            Set<String> sources = new LinkedHashSet<>();
            if (hit.getRetrievalSources() != null) {
                sources.addAll(hit.getRetrievalSources());
            }
            sources.add(channel);
            hit.setRetrievalSources(orderSources(sources));
            if (CHANNEL_VECTOR.equals(channel)) {
                if (hit.getVectorScore() == null) {
                    hit.setVectorScore(hit.getScore());
                }
            } else {
                if (hit.getKeywordScore() == null) {
                    hit.setKeywordScore(hit.getScore());
                }
                if (hit.getScore() == null) {
                    hit.setScore(hit.getKeywordScore());
                }
            }
            out.add(hit);
        }
        return out;
    }

    /** 旧版多查询融合：等权 RRF，保持既有 Multi-Query 行为与 fusionScore 口径。 */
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
                double rrf = 1.0 / (LEGACY_RRF_K + (i + 1));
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

    /**
     * 混合融合：向量/关键词各通道按有效查询列表累加加权 RRF，去重合并双路分与来源。
     */
    private List<RetrievalHit> fuseHybrid(List<List<RetrievalHit>> vectorLists,
                                          List<List<RetrievalHit>> keywordLists,
                                          String fusion, double vectorWeight, double keywordWeight,
                                          int rrfK, int topK) {
        Map<String, HybridFusedHit> fused = new LinkedHashMap<>();
        int firstOrder = 0;
        boolean weighted = KnowledgeBaseSettings.DEFAULT_HYBRID_FUSION.equals(fusion);
        double effectiveVectorWeight = weighted ? vectorWeight : 1.0;
        double effectiveKeywordWeight = weighted ? keywordWeight : 1.0;
        int listCount = Math.max(vectorLists.size(), keywordLists.size());
        for (int queryIndex = 0; queryIndex < listCount; queryIndex++) {
            int listSeq = queryIndex * 2;
            if (queryIndex < vectorLists.size() && effectiveVectorWeight > 0) {
                firstOrder = accumulateHybridList(fused, vectorLists.get(queryIndex),
                        CHANNEL_VECTOR, effectiveVectorWeight, rrfK, listSeq, firstOrder);
            }
            if (queryIndex < keywordLists.size() && effectiveKeywordWeight > 0) {
                firstOrder = accumulateHybridList(fused, keywordLists.get(queryIndex),
                        CHANNEL_KEYWORD, effectiveKeywordWeight, rrfK, listSeq + 1, firstOrder);
            }
        }
        List<HybridFusedHit> sorted = new ArrayList<>(fused.values());
        sorted.sort(Comparator
                .comparingDouble((HybridFusedHit item) -> item.fusion).reversed()
                .thenComparing(item -> item.bestRawScore,
                        Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparingInt(item -> item.firstOrder));
        List<RetrievalHit> out = new ArrayList<>();
        for (int i = 0; i < sorted.size() && i < topK; i++) {
            HybridFusedHit item = sorted.get(i);
            RetrievalHit hit = copyHit(item.bestHit);
            hit.setVectorScore(item.vectorScore);
            hit.setKeywordScore(item.keywordScore);
            hit.setScore(item.vectorScore != null ? item.vectorScore : item.keywordScore);
            hit.setRetrievalSources(orderSources(item.sources));
            hit.setFusionScore(item.fusion);
            hit.setRank(i + 1);
            out.add(hit);
        }
        return out;
    }

    /** 将一条通道列表按 RRF 累加到融合 Map，返回更新后的 firstOrder。 */
    private int accumulateHybridList(Map<String, HybridFusedHit> fused, List<RetrievalHit> list,
                                     String channel, double weight, int rrfK, int listSeq,
                                     int firstOrder) {
        int order = firstOrder;
        for (int i = 0; i < list.size(); i++) {
            RetrievalHit hit = list.get(i);
            if (hit == null) {
                continue;
            }
            String key = hitKey(hit, listSeq, i);
            double contribution = weight / (rrfK + (i + 1));
            HybridFusedHit entry = fused.get(key);
            if (entry == null) {
                entry = new HybridFusedHit(copyHit(hit), contribution, order++);
                entry.sources.add(channel);
                applyChannelScores(entry, hit, channel);
                fused.put(key, entry);
            } else {
                entry.fusion += contribution;
                entry.sources.add(channel);
                applyChannelScores(entry, hit, channel);
                if (preferHit(hit, entry)) {
                    entry.bestHit = copyHit(hit);
                }
            }
            entry.bestRawScore = maxScore(entry.vectorScore, entry.keywordScore);
        }
        return order;
    }

    /** 合并同通道多次出现的最高原始分。 */
    private static void applyChannelScores(HybridFusedHit entry, RetrievalHit hit, String channel) {
        Double score = CHANNEL_VECTOR.equals(channel)
                ? (hit.getVectorScore() != null ? hit.getVectorScore() : hit.getScore())
                : (hit.getKeywordScore() != null ? hit.getKeywordScore() : hit.getScore());
        if (score == null) {
            return;
        }
        if (CHANNEL_VECTOR.equals(channel)) {
            entry.vectorScore = entry.vectorScore == null ? score : Math.max(entry.vectorScore, score);
        } else {
            entry.keywordScore = entry.keywordScore == null ? score : Math.max(entry.keywordScore, score);
        }
    }

    /** 是否用新命中替换融合项中保存的展示/元数据命中。 */
    private static boolean preferHit(RetrievalHit candidate, HybridFusedHit entry) {
        Double candidateScore = candidate.getScore();
        Double currentScore = entry.bestHit == null ? null : entry.bestHit.getScore();
        if (candidateScore != null && (currentScore == null || candidateScore > currentScore)) {
            return true;
        }
        return StringUtils.hasText(candidate.getText())
                && (entry.bestHit == null || !StringUtils.hasText(entry.bestHit.getText()));
    }

    /** 取两个分数中的最大值，忽略空值。 */
    private static Double maxScore(Double first, Double second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        return Math.max(first, second);
    }

    /** 按 vector 在前、keyword 在后输出来源列表。 */
    private static List<String> orderSources(Set<String> sources) {
        LinkedHashSet<String> ordered = new LinkedHashSet<>();
        if (sources != null) {
            if (sources.contains(CHANNEL_VECTOR)) {
                ordered.add(CHANNEL_VECTOR);
            }
            if (sources.contains(CHANNEL_KEYWORD)) {
                ordered.add(CHANNEL_KEYWORD);
            }
            for (String source : sources) {
                if (!CHANNEL_VECTOR.equals(source) && !CHANNEL_KEYWORD.equals(source)) {
                    ordered.add(source);
                }
            }
        }
        return new ArrayList<>(ordered);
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

    /** 复制命中列表。 */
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
        hit.setVectorScore(source.getVectorScore());
        hit.setKeywordScore(source.getKeywordScore());
        hit.setRetrievalSources(source.getRetrievalSources() == null
                ? null : new ArrayList<>(source.getRetrievalSources()));
        hit.setRerankScore(source.getRerankScore());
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

    /** 旧版 RRF 融合中间项。 */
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

    /** 混合检索融合中间项。 */
    private static final class HybridFusedHit {
        private RetrievalHit bestHit;
        private double fusion;
        private Double vectorScore;
        private Double keywordScore;
        private Double bestRawScore;
        private final Set<String> sources = new LinkedHashSet<>();
        private final int firstOrder;

        private HybridFusedHit(RetrievalHit bestHit, double fusion, int firstOrder) {
            this.bestHit = bestHit;
            this.fusion = fusion;
            this.firstOrder = firstOrder;
        }
    }
}
