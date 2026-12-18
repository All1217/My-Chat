package com.mychat.service.knowledge.eval;

import com.mychat.service.knowledge.api.RetrievalHit;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 检索侧指标：Recall@K、Precision@K、MRR、NDCG@K 与汇总平均。
 */
class RagRetrievalMetricsTest {

    @Test
    void perfectMatch() {
        RagRetrievalMetrics.CaseMetrics m = RagRetrievalMetrics.evaluate(
                List.of("a", "b"), hits("a", "b"), 2);

        assertEquals(1.0, m.recallAtK(), 1e-9);
        assertEquals(1.0, m.precisionAtK(), 1e-9);
        assertEquals(1.0, m.mrr(), 1e-9);
        assertEquals(1.0, m.ndcgAtK(), 1e-9);
    }

    @Test
    void partialMatchAtPositionsTwoAndFour() {
        RagRetrievalMetrics.CaseMetrics m = RagRetrievalMetrics.evaluate(
                List.of("a", "b"), hits("x", "a", "y", "b", "z"), 5);

        assertEquals(1.0, m.recallAtK(), 1e-9);
        assertEquals(0.4, m.precisionAtK(), 1e-9);
        assertEquals(0.5, m.mrr(), 1e-9);
        assertEquals(0.6509, m.ndcgAtK(), 1e-4);
    }

    @Test
    void truncatesHitsToKAndAccountsForExpectedRecall() {
        RagRetrievalMetrics.CaseMetrics m = RagRetrievalMetrics.evaluate(
                List.of("a", "b"), hits("x", "a", "b"), 2);

        assertEquals(0.5, m.recallAtK(), 1e-9);
        assertEquals(0.5, m.precisionAtK(), 1e-9);
        assertEquals(0.5, m.mrr(), 1e-9);
        assertEquals(0.3869, m.ndcgAtK(), 1e-4);
    }

    @Test
    void noHitsOrEmptyInputsReturnZero() {
        RagRetrievalMetrics.CaseMetrics noHit = RagRetrievalMetrics.evaluate(
                List.of("a"), List.of(), 3);
        assertEquals(0.0, noHit.recallAtK(), 1e-9);
        assertEquals(0.0, noHit.ndcgAtK(), 1e-9);

        RagRetrievalMetrics.CaseMetrics emptyExpected = RagRetrievalMetrics.evaluate(
                List.of(), hits("a"), 3);
        assertEquals(0.0, emptyExpected.precisionAtK(), 1e-9);

        RagRetrievalMetrics.CaseMetrics invalidK = RagRetrievalMetrics.evaluate(
                List.of("a"), hits("a"), 0);
        assertEquals(0.0, invalidK.mrr(), 1e-9);
    }

    @Test
    void averagesMetricsAcrossCases() {
        RagRetrievalMetrics.CaseMetrics avg = RagRetrievalMetrics.average(List.of(
                new RagRetrievalMetrics.CaseMetrics(0.5, 0.25, 0.5, 0.25),
                new RagRetrievalMetrics.CaseMetrics(1.0, 0.5, 1.0, 0.5)));

        assertEquals(0.75, avg.recallAtK(), 1e-9);
        assertEquals(0.375, avg.precisionAtK(), 1e-9);
        assertEquals(0.75, avg.mrr(), 1e-9);
        assertEquals(0.375, avg.ndcgAtK(), 1e-9);
    }

    private static List<RetrievalHit> hits(String... chunkIds) {
        java.util.ArrayList<RetrievalHit> list = new java.util.ArrayList<>();
        int rank = 1;
        for (String id : chunkIds) {
            RetrievalHit hit = new RetrievalHit();
            hit.setChunkId(id);
            hit.setRank(rank++);
            list.add(hit);
        }
        return list;
    }
}
