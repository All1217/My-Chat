package com.mychat.service.knowledge.api.spi;

import com.mychat.service.knowledge.api.QueryRewriteResult;
import com.mychat.service.knowledge.api.RetrievalRequest;

/**
 * Query 侧扩展点：Query 改写与 Multi-Query 生成，失败时应回退原问题。
 */
public interface QueryRewriter {

    /** 按请求查询模式返回实际执行检索的查询列表。 */
    QueryRewriteResult rewrite(RetrievalRequest request);
}
