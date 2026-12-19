package com.mychat.service.knowledge.impl;

import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.spi.KeywordRetriever;

import java.util.List;

/**
 * 空关键词召回器：用于兼容构造与测试，不访问数据库。
 */
public class NoopKeywordRetriever implements KeywordRetriever {

    /** 始终返回空候选。 */
    @Override
    public List<RetrievalHit> retrieve(RetrievalRequest request) {
        return List.of();
    }
}
