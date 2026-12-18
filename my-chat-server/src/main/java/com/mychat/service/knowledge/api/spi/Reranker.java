package com.mychat.service.knowledge.api.spi;

import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;

import java.util.List;

/**
 * 重排扩展点：当前默认实现透传候选，后续可接入模型或交叉编码器重排。
 */
public interface Reranker {

    /** 对候选片段重排并返回最终顺序。 */
    List<RetrievalHit> rerank(RetrievalRequest request, List<RetrievalHit> candidates);
}
