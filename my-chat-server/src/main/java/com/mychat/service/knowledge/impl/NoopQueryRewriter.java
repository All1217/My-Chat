package com.mychat.service.knowledge.impl;

import com.mychat.service.knowledge.api.QueryRewriteMode;
import com.mychat.service.knowledge.api.QueryRewriteResult;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.spi.QueryRewriter;

import java.util.List;

/**
 * 默认空改写器：不调用模型，始终返回原始问题，供测试与降级装配使用。
 */
public class NoopQueryRewriter implements QueryRewriter {

    /** 原样返回原问题（空请求按原串兜底）。 */
    @Override
    public QueryRewriteResult rewrite(RetrievalRequest request) {
        QueryRewriteMode mode = QueryRewriteMode.fromNullable(request.getQueryMode());
        if (mode == null) {
            mode = QueryRewriteMode.OFF;
        }
        String query = request.getQuery() == null ? "" : request.getQuery().trim();
        return new QueryRewriteResult(mode.wireValue(), List.of(query), false, null);
    }
}
