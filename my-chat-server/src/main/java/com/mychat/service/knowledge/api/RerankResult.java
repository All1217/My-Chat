package com.mychat.service.knowledge.api;

import java.util.List;

/**
 * 精排阶段输出：重排后的命中、是否回退、实际模型与错误摘要。
 */
public record RerankResult(
        List<RetrievalHit> hits,
        boolean fallback,
        String model,
        String error) {

    /** 防御性复制命中列表。 */
    public RerankResult {
        hits = hits == null ? List.of() : List.copyOf(hits);
    }
}
