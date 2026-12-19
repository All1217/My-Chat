package com.mychat.service.knowledge.api;

import java.util.List;

/**
 * 查询改写阶段输出：实际执行查询列表、是否回退与错误摘要。
 */
public record QueryRewriteResult(
        String queryMode,
        List<String> queries,
        boolean fallback,
        String error) {

    /** 防御性复制查询列表。 */
    public QueryRewriteResult {
        queries = queries == null ? List.of() : List.copyOf(queries);
    }
}
