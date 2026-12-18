package com.mychat.service.knowledge.eval;

import com.mychat.service.knowledge.api.RetrievalHit;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * RAG 检索侧纯指标计算：Recall@K、Precision@K、MRR、NDCG@K。
 */
public final class RagRetrievalMetrics {

    /** 指标口径版本，随运行快照落库。 */
    public static final String VERSION = "rag-eval-v1";

    private static final double LOG2 = Math.log(2);

    private RagRetrievalMetrics() {
    }

    /**
     * 单题指标；k、期望集合或命中为空时返回全 0。
     */
    public static CaseMetrics evaluate(Collection<String> expectedChunkIds, List<RetrievalHit> hits, int k) {
        Set<String> expected = expectedSet(expectedChunkIds);
        if (k <= 0 || expected.isEmpty()) {
            return CaseMetrics.zero();
        }
        List<RetrievalHit> top = topHits(hits, k);
        int matched = 0;
        int firstRank = 0;
        double dcg = 0;
        for (int i = 0; i < top.size(); i++) {
            RetrievalHit hit = top.get(i);
            String chunkId = hit == null ? null : hit.getChunkId();
            boolean relevant = chunkId != null && expected.contains(chunkId);
            if (!relevant) {
                continue;
            }
            matched++;
            int rank = i + 1;
            if (firstRank == 0) {
                firstRank = rank;
            }
            dcg += 1.0 / log2(rank + 1);
        }
        double recall = matched / (double) expected.size();
        double precision = matched / (double) k;
        double mrr = firstRank == 0 ? 0 : 1.0 / firstRank;
        double ndcg = ndcg(dcg, expected.size(), k);
        return new CaseMetrics(recall, precision, mrr, ndcg);
    }

    /**
     * 汇总平均；空列表返回全 0。
     */
    public static CaseMetrics average(List<CaseMetrics> metrics) {
        if (metrics == null || metrics.isEmpty()) {
            return CaseMetrics.zero();
        }
        double recall = 0;
        double precision = 0;
        double mrr = 0;
        double ndcg = 0;
        for (CaseMetrics item : metrics) {
            if (item == null) {
                continue;
            }
            recall += item.recallAtK();
            precision += item.precisionAtK();
            mrr += item.mrr();
            ndcg += item.ndcgAtK();
        }
        int n = metrics.size();
        return new CaseMetrics(recall / n, precision / n, mrr / n, ndcg / n);
    }

    /** 去空白并去重期望 chunk ID，保持声明顺序。 */
    private static Set<String> expectedSet(Collection<String> expectedChunkIds) {
        Set<String> set = new LinkedHashSet<>();
        if (expectedChunkIds == null) {
            return set;
        }
        for (String id : expectedChunkIds) {
            if (id != null && !id.isBlank()) {
                set.add(id.trim());
            }
        }
        return set;
    }

    /** 取前 k 条命中（过滤 null）。 */
    private static List<RetrievalHit> topHits(List<RetrievalHit> hits, int k) {
        List<RetrievalHit> top = new ArrayList<>();
        if (hits == null) {
            return top;
        }
        for (RetrievalHit hit : hits) {
            if (hit == null) {
                continue;
            }
            top.add(hit);
            if (top.size() >= k) {
                break;
            }
        }
        return top;
    }

    /** 二值相关度的 NDCG@K：IDCG 取 min(|期望|, K) 个理想位置。 */
    private static double ndcg(double dcg, int expectedSize, int k) {
        int ideal = Math.min(expectedSize, k);
        double idcg = 0;
        for (int rank = 1; rank <= ideal; rank++) {
            idcg += 1.0 / log2(rank + 1);
        }
        return idcg <= 0 ? 0 : dcg / idcg;
    }

    /** log2(x)。 */
    private static double log2(double x) {
        return Math.log(x) / LOG2;
    }

    /**
     * 单题指标。
     */
    public record CaseMetrics(double recallAtK, double precisionAtK, double mrr, double ndcgAtK) {

        /** 全 0 指标。 */
        public static CaseMetrics zero() {
            return new CaseMetrics(0, 0, 0, 0);
        }
    }
}
