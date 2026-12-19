package com.mychat.service.knowledge.impl;

import com.mychat.service.knowledge.api.QueryRewriteResult;
import com.mychat.service.knowledge.api.RerankResult;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.api.spi.CandidateRetriever;
import com.mychat.service.knowledge.api.spi.KeywordRetriever;
import com.mychat.service.knowledge.api.spi.QueryRewriter;
import com.mychat.service.knowledge.api.spi.Reranker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 检索流水线：off/rewrite/multi_query 路由、RRF 融合去重、排名与失败降级。
 */
class DefaultRetrievalPipelineTest {

    private CandidateRetriever candidateRetriever;
    private KeywordRetriever keywordRetriever;
    private Reranker reranker;
    private QueryRewriter queryRewriter;
    private DefaultRetrievalPipeline pipeline;

    @BeforeEach
    void setUp() {
        candidateRetriever = mock(CandidateRetriever.class);
        keywordRetriever = mock(KeywordRetriever.class);
        reranker = mock(Reranker.class);
        queryRewriter = mock(QueryRewriter.class);
        pipeline = new DefaultRetrievalPipeline(candidateRetriever, keywordRetriever, reranker, queryRewriter);
        when(reranker.rerank(any(), any())).thenAnswer(invocation ->
                new RerankResult(invocation.getArgument(1), false, null, null));
        when(keywordRetriever.retrieve(any())).thenReturn(List.of());
    }

    @Test
    void offModeUsesOriginalAndSkipsRewriter() {
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("c1", 0.9)));
        RetrievalRequest request = request("原问题", "off", null, 5);

        RetrievalResult result = pipeline.retrieve(request);

        ArgumentCaptor<RetrievalRequest> captor = ArgumentCaptor.forClass(RetrievalRequest.class);
        verify(candidateRetriever).retrieve(captor.capture());
        assertEquals("原问题", captor.getValue().getQuery());
        verify(queryRewriter, never()).rewrite(any());
        verify(reranker, never()).rerank(any(), any());
        assertEquals("off", result.getQueryMode());
        assertEquals(List.of("原问题"), result.getEffectiveQueries());
        assertFalse(result.isRewriteFallback());
        assertEquals(1, result.getHits().size());
        assertEquals(1, result.getHits().get(0).getRank());
    }

    @Test
    void rewriteModeRetrievesRewrittenQuery() {
        when(queryRewriter.rewrite(any())).thenReturn(
                new QueryRewriteResult("rewrite", List.of("改写查询"), false, null));
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("c1", 0.8)));
        RetrievalRequest request = request("原问题", "rewrite", null, 5);

        RetrievalResult result = pipeline.retrieve(request);

        ArgumentCaptor<RetrievalRequest> captor = ArgumentCaptor.forClass(RetrievalRequest.class);
        verify(candidateRetriever).retrieve(captor.capture());
        assertEquals("改写查询", captor.getValue().getQuery());
        assertEquals("rewrite", result.getQueryMode());
        assertEquals(List.of("改写查询"), result.getEffectiveQueries());
    }

    @Test
    void multiQueryFusesWithRrfAndDedupes() {
        when(queryRewriter.rewrite(any())).thenReturn(
                new QueryRewriteResult("multi_query", List.of("q0", "q1", "q2"), false, null));
        when(candidateRetriever.retrieve(any())).thenAnswer(invocation -> {
            RetrievalRequest req = invocation.getArgument(0);
            return switch (req.getQuery()) {
                case "q0" -> List.of(hit("a", 0.9), hit("b", 0.8));
                case "q1" -> List.of(hit("b", 0.7), hit("c", 0.6));
                case "q2" -> List.of(hit("a", 0.5));
                default -> List.of();
            };
        });
        RetrievalRequest request = request("q0", "multi_query", 2, 2);

        RetrievalResult result = pipeline.retrieve(request);

        verify(candidateRetriever, times(3)).retrieve(any());
        assertEquals("multi_query", result.getQueryMode());
        assertEquals(2, result.getMultiQueryCount());
        assertEquals(List.of("q0", "q1", "q2"), result.getEffectiveQueries());
        assertEquals(2, result.getHits().size());
        RetrievalHit first = result.getHits().get(0);
        RetrievalHit second = result.getHits().get(1);
        assertEquals("a", first.getChunkId());
        assertEquals("b", second.getChunkId());
        assertEquals(1, first.getRank());
        assertEquals(2, second.getRank());
        assertEquals(0.9, first.getScore(), 1e-9);
        assertEquals(0.8, second.getScore(), 1e-9);
        assertEquals(1.0 / 61 + 1.0 / 61, first.getFusionScore(), 1e-9);
        assertEquals(1.0 / 62 + 1.0 / 61, second.getFusionScore(), 1e-9);
    }

    @Test
    void multiQueryRewriterExceptionFallsBackToOriginal() {
        when(queryRewriter.rewrite(any())).thenThrow(new RuntimeException("rewrite down"));
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("c1", 0.7)));
        RetrievalRequest request = request("原问题", "multi_query", 3, 5);

        RetrievalResult result = pipeline.retrieve(request);

        verify(candidateRetriever).retrieve(any());
        assertEquals(List.of("原问题"), result.getEffectiveQueries());
        assertTrue(result.isRewriteFallback());
    }

    @Test
    void rerankerReordersAndRanksAreReassigned() {
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("c1", 0.9), hit("c2", 0.8)));
        when(reranker.rerank(any(), any())).thenReturn(new RerankResult(
                new ArrayList<>(List.of(hit("c2", 0.8), hit("c1", 0.9))), false, "test-model", null));
        RetrievalRequest request = request("q", "off", null, 2);
        request.setRerankEnabled(true);
        request.setRerankCandidateTopK(2);

        RetrievalResult result = pipeline.retrieve(request);

        assertEquals("c2", result.getHits().get(0).getChunkId());
        assertEquals(1, result.getHits().get(0).getRank());
        assertEquals(2, result.getHits().get(1).getRank());
    }

    @Test
    void invalidModeOrCountIsRejected() {
        assertEquals("不支持的查询模式: bad",
                assertThrows(IllegalArgumentException.class,
                        () -> pipeline.retrieve(request("q", "bad", null, 5))).getMessage());
        assertEquals("multiQueryCount 须在 1–5 之间",
                assertThrows(IllegalArgumentException.class,
                        () -> pipeline.retrieve(request("q", "multi_query", 0, 5))).getMessage());
        assertEquals("multiQueryCount 须在 1–5 之间",
                assertThrows(IllegalArgumentException.class,
                        () -> pipeline.retrieve(request("q", "multi_query", 6, 5))).getMessage());
    }

    @Test
    void hybridDisabledDoesNotCallKeywordAndPreservesVectorOnly() {
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("c1", 0.9)));
        RetrievalRequest request = request("q", "off", null, 5);
        request.setHybridEnabled(false);
        request.setHybridVectorWeight(0.1);
        request.setHybridKeywordWeight(0.9);

        RetrievalResult result = pipeline.retrieve(request);

        verify(keywordRetriever, never()).retrieve(any());
        assertFalse(result.isHybridEnabled());
        assertEquals(List.of("vector"), result.getRetrievalChannels());
        assertEquals(1, result.getHits().size());
        assertEquals("c1", result.getHits().get(0).getChunkId());
        assertEquals(0.9, result.getHits().get(0).getVectorScore(), 1e-9);
        assertEquals(List.of("vector"), result.getHits().get(0).getRetrievalSources());
    }

    @Test
    void hybridWeightedRrfFusesChannelsAndMergesSources() {
        when(candidateRetriever.retrieve(any())).thenReturn(
                List.of(hit("a", 0.9), hit("b", 0.8)));
        when(keywordRetriever.retrieve(any())).thenReturn(
                List.of(hit("b", 0.7), hit("c", 0.6)));
        RetrievalRequest request = hybridRequest("q", "weighted_rrf", 0.6, 0.4, 60, 10, 10, 0.2, 2);

        RetrievalResult result = pipeline.retrieve(request);

        verify(keywordRetriever).retrieve(any());
        assertTrue(result.isHybridEnabled());
        assertEquals(List.of("vector", "keyword"), result.getRetrievalChannels());
        assertEquals(2, result.getHits().size());
        RetrievalHit first = result.getHits().get(0);
        RetrievalHit second = result.getHits().get(1);
        assertEquals("b", first.getChunkId());
        assertEquals(List.of("vector", "keyword"), first.getRetrievalSources());
        assertEquals(0.8, first.getVectorScore(), 1e-9);
        assertEquals(0.7, first.getKeywordScore(), 1e-9);
        assertEquals(0.8, first.getScore(), 1e-9);
        assertEquals(0.6 / 62 + 0.4 / 61, first.getFusionScore(), 1e-9);
        assertEquals("a", second.getChunkId());
        assertEquals(List.of("vector"), second.getRetrievalSources());
        assertEquals(0.6 / 61, second.getFusionScore(), 1e-9);
    }

    @Test
    void hybridWeightsCanChangeChannelRanking() {
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("a", 0.9)));
        when(keywordRetriever.retrieve(any())).thenReturn(List.of(hit("b", 0.8)));
        RetrievalRequest vectorFirst = hybridRequest("q", "weighted_rrf", 0.9, 0.1, 60, 10, 10, 0.2, 1);
        RetrievalRequest keywordFirst = hybridRequest("q", "weighted_rrf", 0.1, 0.9, 60, 10, 10, 0.2, 1);

        assertEquals("a", pipeline.retrieve(vectorFirst).getHits().get(0).getChunkId());
        assertEquals("b", pipeline.retrieve(keywordFirst).getHits().get(0).getChunkId());
    }

    @Test
    void defaultWeightsAllowKeywordOnlyHitIntoTopK() {
        List<RetrievalHit> vectorHits = new ArrayList<>();
        for (int i = 1; i <= 10; i++) {
            vectorHits.add(hit("a" + i, 1.0 - i * 0.01));
        }
        when(candidateRetriever.retrieve(any())).thenReturn(vectorHits);
        when(keywordRetriever.retrieve(any())).thenReturn(List.of(hit("kw-only", 0.8)));
        RetrievalRequest request = hybridRequest("q", "weighted_rrf",
                com.mychat.entity.po.KnowledgeBaseSettings.DEFAULT_HYBRID_VECTOR_WEIGHT,
                com.mychat.entity.po.KnowledgeBaseSettings.DEFAULT_HYBRID_KEYWORD_WEIGHT,
                60, 10, 10, 0.2, 5);

        RetrievalResult result = pipeline.retrieve(request);

        assertEquals(5, result.getHits().size());
        assertTrue(result.getHits().stream().map(RetrievalHit::getChunkId).toList().contains("kw-only"));
    }

    @Test
    void hybridRrfModeIgnoresWeights() {
        when(candidateRetriever.retrieve(any())).thenReturn(
                List.of(hit("a", 0.9), hit("b", 0.8)));
        when(keywordRetriever.retrieve(any())).thenReturn(
                List.of(hit("b", 0.7), hit("c", 0.6)));
        RetrievalRequest lowWeight = hybridRequest("q", "rrf", 0.1, 0.9, 60, 10, 10, 0.2, 3);
        RetrievalRequest highWeight = hybridRequest("q", "rrf", 0.9, 0.1, 60, 10, 10, 0.2, 3);

        RetrievalResult low = pipeline.retrieve(lowWeight);
        RetrievalResult high = pipeline.retrieve(highWeight);

        assertEquals(List.of("b", "a", "c"),
                low.getHits().stream().map(RetrievalHit::getChunkId).toList());
        assertEquals(low.getHits().get(0).getFusionScore(),
                high.getHits().get(0).getFusionScore(), 1e-9);
        assertEquals(1.0 / 62 + 1.0 / 61, low.getHits().get(0).getFusionScore(), 1e-9);
    }

    @Test
    void hybridKeywordFailureFallsBackToVectorOnly() {
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("c1", 0.9)));
        when(keywordRetriever.retrieve(any())).thenThrow(new RuntimeException("keyword db down"));
        RetrievalRequest request = hybridRequest("q", "weighted_rrf", 0.6, 0.4, 60, 10, 10, 0.2, 10);

        RetrievalResult result = pipeline.retrieve(request);

        assertTrue(result.isKeywordFallback());
        assertTrue(result.isHybridEnabled());
        assertEquals(List.of("vector"), result.getRetrievalChannels());
        assertEquals(1, result.getHits().size());
        assertEquals("c1", result.getHits().get(0).getChunkId());
        assertEquals(0.6 / 61, result.getHits().get(0).getFusionScore(), 1e-9);
    }

    @Test
    void hybridKeywordEmptyIsNotFallback() {
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("c1", 0.9)));
        when(keywordRetriever.retrieve(any())).thenReturn(List.of());
        RetrievalRequest request = hybridRequest("q", "weighted_rrf", 0.6, 0.4, 60, 10, 10, 0.2, 10);

        RetrievalResult result = pipeline.retrieve(request);

        assertFalse(result.isKeywordFallback());
        assertEquals(List.of("vector", "keyword"), result.getRetrievalChannels());
        assertEquals(1, result.getHits().size());
        assertEquals(List.of("vector"), result.getHits().get(0).getRetrievalSources());
    }

    @Test
    void hybridMultiQueryFusesAcrossQueriesAndChannels() {
        when(queryRewriter.rewrite(any())).thenReturn(
                new QueryRewriteResult("multi_query", List.of("q0", "q1"), false, null));
        when(candidateRetriever.retrieve(any())).thenAnswer(invocation -> {
            RetrievalRequest req = invocation.getArgument(0);
            return switch (req.getQuery()) {
                case "q0" -> List.of(hit("a", 0.9));
                case "q1" -> List.of(hit("b", 0.8));
                default -> List.of();
            };
        });
        when(keywordRetriever.retrieve(any())).thenAnswer(invocation -> {
            RetrievalRequest req = invocation.getArgument(0);
            return "q0".equals(req.getQuery()) ? List.of(hit("a", 0.7)) : List.of(hit("c", 0.6));
        });
        RetrievalRequest request = hybridRequest("q0", "weighted_rrf", 0.6, 0.4, 60, 10, 10, 0.2, 10);
        request.setQueryMode("multi_query");
        request.setMultiQueryCount(2);

        RetrievalResult result = pipeline.retrieve(request);

        verify(candidateRetriever, times(2)).retrieve(any());
        verify(keywordRetriever, times(2)).retrieve(any());
        assertEquals(3, result.getHits().size());
        RetrievalHit first = result.getHits().get(0);
        assertEquals("a", first.getChunkId());
        assertEquals(List.of("vector", "keyword"), first.getRetrievalSources());
        assertEquals(0.9, first.getVectorScore(), 1e-9);
        assertEquals(0.7, first.getKeywordScore(), 1e-9);
    }

    @Test
    void hybridValidationRejectsInvalidOptions() {
        RetrievalRequest badFusion = hybridRequest("q", "linear", 0.6, 0.4, 60, 10, 10, 0.2, 5);
        assertEquals("不支持的融合方式: linear",
                assertThrows(IllegalArgumentException.class, () -> pipeline.retrieve(badFusion)).getMessage());
        RetrievalRequest zeroWeights = hybridRequest("q", "weighted_rrf", 0, 0, 60, 10, 10, 0.2, 5);
        assertEquals("hybridVectorWeight 与 hybridKeywordWeight 不能同时为 0",
                assertThrows(IllegalArgumentException.class, () -> pipeline.retrieve(zeroWeights)).getMessage());
        RetrievalRequest badK = hybridRequest("q", "weighted_rrf", 0.6, 0.4, 0, 10, 10, 0.2, 5);
        assertEquals("hybridRrfK 须在 1–100 之间",
                assertThrows(IllegalArgumentException.class, () -> pipeline.retrieve(badK)).getMessage());
        RetrievalRequest badMinMatch = hybridRequest("q", "weighted_rrf", 0.6, 0.4, 60, 10, 10, 1.2, 5);
        assertEquals("hybridKeywordMinMatch 须在 0–1 之间",
                assertThrows(IllegalArgumentException.class, () -> pipeline.retrieve(badMinMatch)).getMessage());
    }

    @Test
    void hybridCandidateTopKPassedToSubRequests() {
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("a", 0.9)));
        when(keywordRetriever.retrieve(any())).thenReturn(List.of());
        RetrievalRequest request = hybridRequest("q", "weighted_rrf", 0.6, 0.4, 60, 17, 13, 0.35, 5);

        pipeline.retrieve(request);

        ArgumentCaptor<RetrievalRequest> captor = ArgumentCaptor.forClass(RetrievalRequest.class);
        verify(candidateRetriever).retrieve(captor.capture());
        assertEquals(17, captor.getValue().getHybridVectorTopK());
        assertEquals(13, captor.getValue().getHybridKeywordTopK());
        assertEquals(0.35, captor.getValue().getHybridKeywordMinMatch(), 1e-9);
        assertTrue(captor.getValue().getHybridEnabled());
    }

    @Test
    void rerankEnabledExpandsCandidatePoolAndAppliesThresholdAndTopK() {
        when(candidateRetriever.retrieve(any())).thenReturn(
                List.of(hit("c1", 0.9), hit("c2", 0.8), hit("c3", 0.7)));
        RetrievalHit rerankThird = hit("c3", 0.7);
        rerankThird.setRerankScore(0.9);
        RetrievalHit rerankSecond = hit("c2", 0.8);
        rerankSecond.setRerankScore(0.5);
        RetrievalHit rerankFirst = hit("c1", 0.9);
        rerankFirst.setRerankScore(0.1);
        when(reranker.rerank(any(), any())).thenReturn(new RerankResult(
                List.of(rerankThird, rerankSecond, rerankFirst), false, "test-rerank", null));
        RetrievalRequest request = request("q", "off", null, 1);
        request.setRerankEnabled(true);
        request.setRerankCandidateTopK(3);
        request.setRerankScoreThreshold(0.4);

        RetrievalResult result = pipeline.retrieve(request);

        ArgumentCaptor<List<RetrievalHit>> candidatesCaptor = ArgumentCaptor.forClass(List.class);
        verify(reranker).rerank(any(), candidatesCaptor.capture());
        assertEquals(3, candidatesCaptor.getValue().size());
        assertTrue(result.isRerankEnabled());
        assertEquals(3, result.getRerankCandidateTopK());
        assertEquals(0.4, result.getRerankScoreThreshold(), 1e-9);
        assertFalse(result.isRerankFallback());
        assertEquals("test-rerank", result.getRerankModel());
        assertEquals(1, result.getHits().size());
        assertEquals("c3", result.getHits().get(0).getChunkId());
        assertEquals(0.9, result.getHits().get(0).getRerankScore(), 1e-9);
        assertEquals(1, result.getHits().get(0).getRank());
    }

    @Test
    void rerankFallbackUsesPreRerankOrder() {
        when(candidateRetriever.retrieve(any())).thenReturn(
                List.of(hit("c1", 0.9), hit("c2", 0.8), hit("c3", 0.7)));
        when(reranker.rerank(any(), any())).thenReturn(new RerankResult(
                List.of(hit("c3", 0.7)), true, "test-rerank", "timeout"));
        RetrievalRequest request = request("q", "off", null, 2);
        request.setRerankEnabled(true);
        request.setRerankCandidateTopK(3);

        RetrievalResult result = pipeline.retrieve(request);

        assertTrue(result.isRerankFallback());
        assertEquals("test-rerank", result.getRerankModel());
        assertEquals(2, result.getHits().size());
        assertEquals(List.of("c1", "c2"),
                result.getHits().stream().map(RetrievalHit::getChunkId).toList());
        assertNull(result.getHits().get(0).getRerankScore());
    }

    @Test
    void rerankSkippedWhenSingleCandidate() {
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("c1", 0.9)));
        RetrievalRequest request = request("q", "off", null, 5);
        request.setRerankEnabled(true);
        request.setRerankCandidateTopK(20);

        RetrievalResult result = pipeline.retrieve(request);

        verify(reranker, never()).rerank(any(), any());
        assertFalse(result.isRerankFallback());
        assertTrue(result.isRerankEnabled());
        assertEquals(1, result.getHits().size());
    }

    @Test
    void rerankOptionsPassedToRetrieversAndDisabledSkipsReranker() {
        when(candidateRetriever.retrieve(any())).thenReturn(
                List.of(hit("c1", 0.9), hit("c2", 0.8)));
        RetrievalRequest request = request("q", "off", null, 5);
        request.setRerankEnabled(true);
        request.setRerankCandidateTopK(17);
        request.setRerankScoreThreshold(0.3);

        pipeline.retrieve(request);

        ArgumentCaptor<RetrievalRequest> captor = ArgumentCaptor.forClass(RetrievalRequest.class);
        verify(candidateRetriever).retrieve(captor.capture());
        assertTrue(captor.getValue().getRerankEnabled());
        assertEquals(17, captor.getValue().getRerankCandidateTopK());
        assertEquals(0.3, captor.getValue().getRerankScoreThreshold(), 1e-9);

        RetrievalRequest disabled = request("q", "off", null, 5);
        disabled.setRerankEnabled(false);
        pipeline.retrieve(disabled);
        verify(reranker, times(1)).rerank(any(), any());
    }

    @Test
    void rerankValidationRejectsInvalidRange() {
        RetrievalRequest badPool = request("q", "off", null, 5);
        badPool.setRerankEnabled(true);
        badPool.setRerankCandidateTopK(51);
        assertEquals("rerankCandidateTopK 须在 1–50 之间",
                assertThrows(IllegalArgumentException.class, () -> pipeline.retrieve(badPool)).getMessage());
        RetrievalRequest badThreshold = request("q", "off", null, 5);
        badThreshold.setRerankEnabled(true);
        badThreshold.setRerankScoreThreshold(1.1);
        assertEquals("rerankScoreThreshold 须在 0–1 之间",
                assertThrows(IllegalArgumentException.class, () -> pipeline.retrieve(badThreshold)).getMessage());
    }

    /** arc metadata 过滤透传到检索器；不支持的过滤 key 仍拒绝。 */
    @Test
    void metadataArcFilterPassesThroughAndUnsupportedKeyRejected() {
        when(candidateRetriever.retrieve(any())).thenReturn(List.of(hit("c1", 0.9)));
        RetrievalRequest request = request("q", "off", null, 5);
        request.setMetadataFilters(Map.of("arc", "chapter010"));

        pipeline.retrieve(request);

        ArgumentCaptor<RetrievalRequest> captor = ArgumentCaptor.forClass(RetrievalRequest.class);
        verify(candidateRetriever).retrieve(captor.capture());
        assertEquals("chapter010", captor.getValue().getMetadataFilters().get("arc"));

        RetrievalRequest bad = request("q", "off", null, 5);
        bad.setMetadataFilters(Map.of("foo", "bar"));
        assertThrows(IllegalArgumentException.class, () -> pipeline.retrieve(bad));
    }

    private static RetrievalRequest request(String query, String mode, Integer count, int topK) {
        RetrievalRequest request = new RetrievalRequest();
        request.setKbId("kb-1");
        request.setQuery(query);
        request.setTopK(topK);
        request.setSimilarityThreshold(0.5);
        request.setQueryMode(mode);
        request.setMultiQueryCount(count);
        return request;
    }

    private static RetrievalHit hit(String chunkId, double score) {
        RetrievalHit hit = new RetrievalHit();
        hit.setChunkId(chunkId);
        hit.setText("text-" + chunkId);
        hit.setScore(score);
        return hit;
    }

    private static RetrievalRequest hybridRequest(String query, String fusion, double vectorWeight,
                                                  double keywordWeight, int rrfK, int vectorTopK,
                                                  int keywordTopK, double minMatch, int topK) {
        RetrievalRequest request = request(query, "off", null, topK);
        request.setHybridEnabled(true);
        request.setHybridFusion(fusion);
        request.setHybridVectorWeight(vectorWeight);
        request.setHybridKeywordWeight(keywordWeight);
        request.setHybridRrfK(rrfK);
        request.setHybridVectorTopK(vectorTopK);
        request.setHybridKeywordTopK(keywordTopK);
        request.setHybridKeywordMinMatch(minMatch);
        return request;
    }
}
