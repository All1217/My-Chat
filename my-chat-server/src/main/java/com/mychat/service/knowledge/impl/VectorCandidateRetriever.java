package com.mychat.service.knowledge.impl;

import com.mychat.entity.po.KnowledgeBaseSettings;
import com.mychat.service.knowledge.KbSearchRequests;
import com.mychat.service.knowledge.api.KnowledgeMetadataKeys;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.spi.CandidateRetriever;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 默认候选召回：按单知识库过滤执行向量相似度检索，行为与改造前一致。
 */
@Component
public class VectorCandidateRetriever implements CandidateRetriever {

    private final VectorStore vectorStore;

    /** 注入 Spring AI 向量存储。 */
    public VectorCandidateRetriever(VectorStore vectorStore) {
        this.vectorStore = vectorStore;
    }

    /** 执行向量检索并按返回顺序映射为结构化命中。 */
    @Override
    public List<RetrievalHit> retrieve(RetrievalRequest request) {
        int topK = Boolean.TRUE.equals(request.getHybridEnabled())
                && request.getHybridVectorTopK() != null
                ? request.getHybridVectorTopK()
                : KnowledgeBaseSettings.topKOrDefault(request.getTopK());
        if (Boolean.TRUE.equals(request.getRerankEnabled()) && request.getRerankCandidateTopK() != null) {
            int pool = Math.max(KnowledgeBaseSettings.MIN_RERANK_CANDIDATE_TOP_K,
                    Math.min(KnowledgeBaseSettings.MAX_RERANK_CANDIDATE_TOP_K,
                            request.getRerankCandidateTopK()));
            topK = Math.max(topK, pool);
        }
        double threshold = KnowledgeBaseSettings.thresholdOrDefault(request.getSimilarityThreshold());
        SearchRequest searchRequest = KbSearchRequests.filtered(request.getKbId(), topK, threshold,
                        request.getMetadataFilters())
                .query(request.getQuery())
                .build();
        List<Document> docs = vectorStore.similaritySearch(searchRequest);
        if (docs == null || docs.isEmpty()) {
            return List.of();
        }
        List<RetrievalHit> hits = new ArrayList<>(docs.size());
        for (int i = 0; i < docs.size(); i++) {
            hits.add(toHit(docs.get(i), i + 1));
        }
        return hits;
    }

    /** 把 VectorStore 文档转成公开命中模型，优先使用未截断的原始片段。 */
    static RetrievalHit toHit(Document doc, int rank) {
        RetrievalHit hit = new RetrievalHit();
        Map<String, Object> meta = doc.getMetadata();
        String original = meta != null ? stringMeta(meta, KnowledgeMetadataKeys.ORIGINAL) : null;
        hit.setText(StringUtils.hasText(original) ? original : doc.getText());
        Double score = scoreOf(doc);
        hit.setScore(score);
        hit.setVectorScore(score);
        hit.setRetrievalSources(new ArrayList<>(List.of("vector")));
        hit.setChunkId(doc.getId());
        hit.setRank(rank);
        if (meta != null) {
            hit.setFilename(stringMeta(meta, KnowledgeMetadataKeys.FILENAME));
            hit.setDocumentId(stringMeta(meta, KnowledgeMetadataKeys.DOCUMENT_ID));
            hit.setKbId(stringMeta(meta, KnowledgeMetadataKeys.KB_ID));
            hit.setParentId(stringMeta(meta, KnowledgeMetadataKeys.PARENT_ID));
            String summary = stringMeta(meta, KnowledgeMetadataKeys.SUMMARY);
            hit.setSummary(StringUtils.hasText(summary) ? summary : null);
        }
        return hit;
    }

    /** 读取向量分数，缺失时兼容 metadata.score / metadata.distance。 */
    private static Double scoreOf(Document doc) {
        if (doc.getScore() != null) {
            return doc.getScore();
        }
        Map<String, Object> meta = doc.getMetadata();
        if (meta == null) {
            return null;
        }
        Object raw = meta.get(KnowledgeMetadataKeys.SCORE);
        if (raw == null) {
            raw = meta.get(KnowledgeMetadataKeys.DISTANCE);
        }
        if (raw instanceof Number n) {
            return n.doubleValue();
        }
        return null;
    }

    /** metadata 值转字符串。 */
    private static String stringMeta(Map<String, Object> meta, String key) {
        Object v = meta.get(key);
        return v == null ? null : String.valueOf(v);
    }
}
