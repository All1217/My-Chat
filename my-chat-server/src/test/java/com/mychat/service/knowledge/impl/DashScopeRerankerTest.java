package com.mychat.service.knowledge.impl;

import com.mychat.config.RerankProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.service.knowledge.api.RerankResult;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * 百炼精排适配器：端点派生、请求体、分数映射、未返回候选保留与失败回退。
 */
class DashScopeRerankerTest {

    private static final String ENDPOINT = "https://rerank.example/compatible-api/v1/reranks";

    private RerankProperties properties;
    private RestClient.Builder builder;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        properties = new RerankProperties();
        properties.setBaseUrl(ENDPOINT);
        properties.setApiKey("test-key");
        properties.setModel("qwen3-rerank");
        properties.setMaxDocChars(5);
        builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
    }

    @Test
    void resolvesEndpointFromEmbeddingBaseUrl() {
        assertEquals(ENDPOINT, DashScopeReranker.resolveEndpoint(ENDPOINT, ""));
        assertEquals("https://ws-demo.cn-beijing.maas.aliyuncs.com/compatible-api/v1/reranks",
                DashScopeReranker.resolveEndpoint("",
                        "https://ws-demo.cn-beijing.maas.aliyuncs.com/compatible-mode/v1"));
        assertEquals("", DashScopeReranker.resolveEndpoint("", "https://example.com/v1"));
        assertEquals("", DashScopeReranker.resolveEndpoint("", ""));
    }

    @Test
    void postsOpenAiCompatibleRequestAndMapsScores() {
        server.expect(requestTo(ENDPOINT))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string(containsString("\"model\":\"qwen3-rerank\"")))
                .andExpect(content().string(containsString("\"query\":\"sla query\"")))
                .andExpect(content().string(containsString("\"top_n\":2")))
                .andExpect(content().string(containsString("\"documents\":[\"alpha\",\"beta-\"]")))
                .andRespond(withSuccess("""
                        {"results":[
                          {"index":1,"relevance_score":0.9},
                          {"index":0,"relevance_score":0.2}
                        ]}
                        """, MediaType.APPLICATION_JSON));
        DashScopeReranker reranker = new DashScopeReranker(properties, builder.build(), "", new ObjectMapper());
        RetrievalHit first = hit("c1", "alpha-long");
        RetrievalHit second = hit("c2", "beta-long");
        first.setVectorScore(0.8);
        first.setFusionScore(0.03);

        RerankResult result = reranker.rerank(request(), List.of(first, second));

        server.verify();
        assertFalse(result.fallback());
        assertEquals("qwen3-rerank", result.model());
        assertEquals(2, result.hits().size());
        assertEquals("c2", result.hits().get(0).getChunkId());
        assertEquals(0.9, result.hits().get(0).getRerankScore(), 1e-9);
        assertEquals("alpha-long", result.hits().get(1).getText());
        assertEquals(0.2, result.hits().get(1).getRerankScore(), 1e-9);
        assertEquals(0.8, result.hits().get(1).getVectorScore(), 1e-9);
        assertEquals(0.03, result.hits().get(1).getFusionScore(), 1e-9);
    }

    @Test
    void keepsUnreturnedCandidatesAfterScoredHits() {
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess("""
                        {"results":[{"index":1,"relevance_score":0.9}]}
                        """, MediaType.APPLICATION_JSON));
        DashScopeReranker reranker = new DashScopeReranker(properties, builder.build(), "", new ObjectMapper());

        RerankResult result = reranker.rerank(request(), List.of(hit("c1", "a"), hit("c2", "b")));

        assertFalse(result.fallback());
        assertEquals(List.of("c2", "c1"),
                result.hits().stream().map(RetrievalHit::getChunkId).toList());
        assertEquals(0.9, result.hits().get(0).getRerankScore(), 1e-9);
        assertNull(result.hits().get(1).getRerankScore());
    }

    @Test
    void invalidOrEmptyResponseFallsBack() {
        server.expect(requestTo(ENDPOINT))
                .andRespond(withSuccess("{\"results\":[]}", MediaType.APPLICATION_JSON));
        DashScopeReranker reranker = new DashScopeReranker(properties, builder.build(), "", new ObjectMapper());

        RerankResult result = reranker.rerank(request(), List.of(hit("c1", "a"), hit("c2", "b")));

        assertTrue(result.fallback());
        assertEquals(List.of("c1", "c2"),
                result.hits().stream().map(RetrievalHit::getChunkId).toList());
        assertEquals("qwen3-rerank", result.model());
        assertTrue(result.error().contains("无有效结果"));
    }

    @Test
    void httpErrorFallsBack() {
        server.expect(requestTo(ENDPOINT)).andRespond(withServerError());
        DashScopeReranker reranker = new DashScopeReranker(properties, builder.build(), "", new ObjectMapper());

        RerankResult result = reranker.rerank(request(), List.of(hit("c1", "a"), hit("c2", "b")));

        assertTrue(result.fallback());
        assertEquals(List.of("c1", "c2"),
                result.hits().stream().map(RetrievalHit::getChunkId).toList());
        assertEquals("InternalServerError", result.error());
    }

    @Test
    void missingKeyFallsBackWithoutCallingHttp() {
        properties.setApiKey("");
        server = MockRestServiceServer.bindTo(builder).build();
        DashScopeReranker reranker = new DashScopeReranker(properties, builder.build(), "", new ObjectMapper());

        RerankResult result = reranker.rerank(request(), List.of(hit("c1", "a"), hit("c2", "b")));

        server.verify();
        assertTrue(result.fallback());
        assertEquals(List.of("c1", "c2"),
                result.hits().stream().map(RetrievalHit::getChunkId).toList());
        assertTrue(result.error().contains("未配置"));
    }

    @Test
    void singleCandidateSkipsProvider() {
        DashScopeReranker reranker = new DashScopeReranker(properties, builder.build(), "", new ObjectMapper());

        RerankResult result = reranker.rerank(request(), List.of(hit("c1", "a")));

        server.verify();
        assertFalse(result.fallback());
        assertEquals(1, result.hits().size());
    }

    private static RetrievalRequest request() {
        RetrievalRequest request = new RetrievalRequest();
        request.setKbId("kb-1");
        request.setQuery("sla query");
        return request;
    }

    private static RetrievalHit hit(String chunkId, String text) {
        RetrievalHit hit = new RetrievalHit();
        hit.setChunkId(chunkId);
        hit.setText(text);
        hit.setScore(0.7);
        hit.setRetrievalSources(new ArrayList<>(List.of("vector")));
        return hit;
    }
}
