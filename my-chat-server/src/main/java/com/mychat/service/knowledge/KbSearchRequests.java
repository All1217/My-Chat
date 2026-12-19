package com.mychat.service.knowledge;

import com.mychat.service.knowledge.api.KnowledgeMetadataKeys;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.util.StringUtils;

import java.util.Map;

/**
 * 按知识库构造向量检索请求（问答 Advisor 与召回测试共用滤条件）。
 */
public final class KbSearchRequests {

    private KbSearchRequests() {
    }

    /**
     * 已设 topK、阈值与 kbId 过滤；query 由 Advisor 或召回测试再填。
     */
    public static SearchRequest.Builder filtered(String kbId, int topK, double threshold) {
        return filtered(kbId, topK, threshold, null);
    }

    /** 在 kbId 过滤之上叠加受支持的 metadata 过滤（当前支持 arc）。 */
    public static SearchRequest.Builder filtered(String kbId, int topK, double threshold,
                                                 Map<String, Object> metadataFilters) {
        String id = kbId == null ? "" : kbId.trim();
        StringBuilder expression = new StringBuilder(KnowledgeMetadataKeys.KB_ID)
                .append(" == '").append(id.replace("'", "")).append('\'');
        String arcExpression = KnowledgeMetadataFilters.vectorExpression(metadataFilters);
        if (StringUtils.hasText(arcExpression)) {
            expression.append(" && (").append(arcExpression).append(')');
        }
        return SearchRequest.builder()
                .topK(topK)
                .similarityThreshold(threshold)
                .filterExpression(expression.toString());
    }
}
