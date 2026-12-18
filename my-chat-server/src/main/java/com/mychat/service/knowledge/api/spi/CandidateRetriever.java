package com.mychat.service.knowledge.api.spi;

import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;

import java.util.List;

/**
 * 候选召回扩展点：当前默认实现为单库向量检索，后续混合检索可替换或组合。
 */
public interface CandidateRetriever {

    /** 按请求召回候选片段，保持相关度顺序。 */
    List<RetrievalHit> retrieve(RetrievalRequest request);
}
