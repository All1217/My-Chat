package com.mychat.service.knowledge.api.spi;

import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;

import java.util.List;

/**
 * 关键词召回扩展点：与向量召回互补，供混合检索融合使用。
 */
public interface KeywordRetriever {

    /** 按请求召回关键词候选片段，保持相关度顺序。 */
    List<RetrievalHit> retrieve(RetrievalRequest request);
}
