package com.mychat.service.knowledge.impl;

import com.mychat.service.knowledge.api.QueryRewriteResult;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.api.spi.CandidateRetriever;
import com.mychat.service.knowledge.api.spi.QueryRewriter;
import com.mychat.service.knowledge.api.spi.Reranker;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
    private Reranker reranker;
    private QueryRewriter queryRewriter;
    private DefaultRetrievalPipeline pipeline;

    @BeforeEach
    void setUp() {
        candidateRetriever = mock(CandidateRetriever.class);
        reranker = mock(Reranker.class);
        queryRewriter = mock(QueryRewriter.class);
        pipeline = new DefaultRetrievalPipeline(candidateRetriever, reranker, queryRewriter);
        when(reranker.rerank(any(), any())).thenAnswer(invocation -> invocation.getArgument(1));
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
        when(reranker.rerank(any(), any())).thenReturn(
                new ArrayList<>(List.of(hit("c2", 0.8), hit("c1", 0.9))));
        RetrievalRequest request = request("q", "off", null, 2);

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
}
