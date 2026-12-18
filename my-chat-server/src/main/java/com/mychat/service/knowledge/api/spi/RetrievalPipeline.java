package com.mychat.service.knowledge.api.spi;

import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;

/**
 * 检索阶段扩展点：组合候选召回与重排，返回结构化结果。
 */
public interface RetrievalPipeline {

    /** 执行一次检索。 */
    RetrievalResult retrieve(RetrievalRequest request);
}
