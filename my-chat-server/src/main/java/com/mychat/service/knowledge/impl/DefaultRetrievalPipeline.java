package com.mychat.service.knowledge.impl;

import com.mychat.service.knowledge.api.KbScope;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.api.spi.CandidateRetriever;
import com.mychat.service.knowledge.api.spi.Reranker;
import com.mychat.service.knowledge.api.spi.RetrievalPipeline;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 默认检索流水线：校验当前支持范围后，依次执行候选召回与重排。
 */
@Component
public class DefaultRetrievalPipeline implements RetrievalPipeline {

    private final CandidateRetriever candidateRetriever;
    private final Reranker reranker;

    /** 注入候选召回与重排阶段。 */
    public DefaultRetrievalPipeline(CandidateRetriever candidateRetriever, Reranker reranker) {
        this.candidateRetriever = candidateRetriever;
        this.reranker = reranker;
    }

    /** 执行一次检索；当前只支持 vector 策略且不接受 metadata 过滤条件。 */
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
        List<RetrievalHit> candidates = candidateRetriever.retrieve(request);
        if (candidates == null) {
            candidates = List.of();
        }
        List<RetrievalHit> finalHits = reranker.rerank(request, candidates);
        if (finalHits == null) {
            finalHits = List.of();
        }
        RetrievalResult result = new RetrievalResult();
        result.setKbId(request.getKbId());
        result.setCatalogUsed(false);
        result.setChunkHits(finalHits.size());
        result.setHits(new ArrayList<>(finalHits));
        return result;
    }
}
