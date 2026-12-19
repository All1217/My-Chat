package com.mychat.service.knowledge.impl;

import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RerankResult;
import com.mychat.service.knowledge.api.spi.Reranker;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * 默认重排实现：不改变候选顺序，保持当前无 Rerank 行为。
 */
@Component
public class NoopReranker implements Reranker {

    /** 原样返回候选片段，不访问模型。 */
    @Override
    public RerankResult rerank(RetrievalRequest request, List<RetrievalHit> candidates) {
        return new RerankResult(candidates == null ? List.of() : candidates, false, null, null);
    }
}
