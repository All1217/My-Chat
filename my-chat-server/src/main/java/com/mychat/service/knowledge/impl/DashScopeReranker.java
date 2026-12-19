package com.mychat.service.knowledge.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.config.RerankProperties;
import com.mychat.service.knowledge.api.RerankResult;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.spi.Reranker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 阿里云百炼 qwen3-rerank 适配器：OpenAI 兼容 /reranks 接口，失败/未配置自动回退。
 */
@Slf4j
@Primary
@Component
public class DashScopeReranker implements Reranker {

    private final RerankProperties properties;
    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String endpoint;
    private final String model;

    /** 注入配置、专用 RestClient 与现有 embedding 基址（用于派生兼容端点）。 */
    public DashScopeReranker(
            RerankProperties properties,
            @Qualifier("rerankRestClient") RestClient restClient,
            @Value("${spring.ai.openai.embedding.base-url:}") String embeddingBaseUrl,
            ObjectMapper objectMapper) {
        this.properties = properties;
        this.restClient = restClient;
        this.objectMapper = objectMapper;
        this.endpoint = resolveEndpoint(properties.getBaseUrl(), embeddingBaseUrl);
        this.model = StringUtils.hasText(properties.getModel())
                ? properties.getModel().trim() : "qwen3-rerank";
    }

    /** 调用百炼精排；任何异常/未配置/非法响应都回退原候选顺序。 */
    @Override
    public RerankResult rerank(RetrievalRequest request, List<RetrievalHit> candidates) {
        List<RetrievalHit> safe = candidates == null ? List.of() : candidates;
        if (safe.size() < 2) {
            return new RerankResult(copyHits(safe), false, model, null);
        }
        if (!StringUtils.hasText(properties.getApiKey()) || !StringUtils.hasText(endpoint)) {
            log.warn("Rerank 未配置 API Key 或端点，回退融合顺序 candidates={}", safe.size());
            return fallback(safe, model, "rerank provider 未配置");
        }
        try {
            Map<String, Object> body = buildRequestBody(request.getQuery(), safe);
            String raw = restClient.post()
                    .uri(endpoint)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey().trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(String.class);
            JsonNode response = raw == null || raw.isBlank() ? null : objectMapper.readTree(raw);
            List<RetrievalHit> ranked = parseResponse(response, safe);
            if (ranked == null) {
                log.warn("Rerank 返回无有效结果，回退融合顺序 candidates={}", safe.size());
                return fallback(safe, model, "rerank 返回无有效结果");
            }
            return new RerankResult(ranked, false, model, null);
        } catch (Exception exception) {
            log.warn("Rerank 调用失败，回退融合顺序 candidates={} error={}",
                    safe.size(), exception.getClass().getSimpleName());
            return fallback(safe, model, exception.getClass().getSimpleName());
        }
    }

    /** 构造 OpenAI 兼容 rerank 请求体；文档文本按配置截断。 */
    private Map<String, Object> buildRequestBody(String query, List<RetrievalHit> candidates) {
        int maxChars = properties.getMaxDocChars() > 0 ? properties.getMaxDocChars() : 2000;
        List<String> docs = new ArrayList<>(candidates.size());
        for (RetrievalHit hit : candidates) {
            String text = hit == null || hit.getText() == null ? "" : hit.getText();
            docs.add(text.length() <= maxChars ? text : text.substring(0, maxChars));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("query", query == null ? "" : query);
        body.put("documents", docs);
        body.put("top_n", docs.size());
        body.put("return_documents", false);
        return body;
    }

    /** 解析 results[].index / relevance_score，按分数稳定排序并保留未返回候选。 */
    private static List<RetrievalHit> parseResponse(JsonNode response, List<RetrievalHit> candidates) {
        JsonNode results = response == null ? null : response.path("results");
        if (results == null || !results.isArray() || results.isEmpty()) {
            return null;
        }
        Map<Integer, Double> scores = new LinkedHashMap<>();
        for (JsonNode node : results) {
            int index = node.path("index").asInt(-1);
            JsonNode scoreNode = node.path("relevance_score");
            if (index < 0 || index >= candidates.size() || !scoreNode.isNumber()) {
                continue;
            }
            double score = scoreNode.asDouble();
            if (Double.isNaN(score) || Double.isInfinite(score)) {
                continue;
            }
            scores.putIfAbsent(index, score);
        }
        if (scores.isEmpty()) {
            return null;
        }
        List<Map.Entry<Integer, Double>> ordered = new ArrayList<>(scores.entrySet());
        ordered.sort(Comparator.<Map.Entry<Integer, Double>>comparingDouble(Map.Entry::getValue).reversed()
                .thenComparingInt(Map.Entry::getKey));
        List<RetrievalHit> out = new ArrayList<>(candidates.size());
        Set<Integer> seen = new HashSet<>();
        for (Map.Entry<Integer, Double> entry : ordered) {
            RetrievalHit hit = copyHit(candidates.get(entry.getKey()));
            hit.setRerankScore(entry.getValue());
            out.add(hit);
            seen.add(entry.getKey());
        }
        for (int i = 0; i < candidates.size(); i++) {
            if (!seen.contains(i)) {
                out.add(copyHit(candidates.get(i)));
            }
        }
        return out;
    }

    /** 解析完整端点：显式 base-url 优先，否则由 embedding base-url 派生兼容 reranks 端点。 */
    static String resolveEndpoint(String baseUrl, String embeddingBaseUrl) {
        if (StringUtils.hasText(baseUrl)) {
            return baseUrl.trim();
        }
        if (!StringUtils.hasText(embeddingBaseUrl)) {
            return "";
        }
        String base = embeddingBaseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        if (base.endsWith("/compatible-mode/v1")) {
            return base.substring(0, base.length() - "/compatible-mode/v1".length())
                    + "/compatible-api/v1/reranks";
        }
        if (base.endsWith("/compatible-api/v1")) {
            return base + "/reranks";
        }
        return "";
    }

    /** 回退结果：保持原候选顺序。 */
    private static RerankResult fallback(List<RetrievalHit> candidates, String model, String error) {
        return new RerankResult(copyHits(candidates), true, model, error);
    }

    /** 复制候选列表。 */
    private static List<RetrievalHit> copyHits(List<RetrievalHit> hits) {
        List<RetrievalHit> out = new ArrayList<>();
        for (RetrievalHit hit : hits) {
            if (hit != null) {
                out.add(copyHit(hit));
            }
        }
        return out;
    }

    /** 复制单条命中的全部业务字段。 */
    private static RetrievalHit copyHit(RetrievalHit source) {
        RetrievalHit hit = new RetrievalHit();
        hit.setText(source.getText());
        hit.setScore(source.getScore());
        hit.setFilename(source.getFilename());
        hit.setDocumentId(source.getDocumentId());
        hit.setKbId(source.getKbId());
        hit.setChunkId(source.getChunkId());
        hit.setParentId(source.getParentId());
        hit.setSummary(source.getSummary());
        hit.setKind(source.getKind());
        hit.setRank(source.getRank());
        hit.setFusionScore(source.getFusionScore());
        hit.setVectorScore(source.getVectorScore());
        hit.setKeywordScore(source.getKeywordScore());
        hit.setRetrievalSources(source.getRetrievalSources() == null
                ? null : new ArrayList<>(source.getRetrievalSources()));
        hit.setRerankScore(source.getRerankScore());
        return hit;
    }
}
