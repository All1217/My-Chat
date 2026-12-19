package com.mychat.service.knowledge.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.service.knowledge.api.QueryRewriteMode;
import com.mychat.service.knowledge.api.QueryRewriteResult;
import com.mychat.service.knowledge.api.RetrievalRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 查询改写器：模式路由、JSON 解析、去重截断与失败回退。
 */
class LlmQueryRewriterTest {

    private ChatClient chatClient;
    private LlmQueryRewriter rewriter;

    @BeforeEach
    void setUp() {
        chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        rewriter = new LlmQueryRewriter(chatClient, new ObjectMapper());
    }

    @Test
    void offModeDoesNotCallModel() {
        QueryRewriteResult result = rewriter.rewrite(request("原问题", "off", null));

        assertEquals("off", result.queryMode());
        assertEquals(java.util.List.of("原问题"), result.queries());
        assertFalse(result.fallback());
        verify(chatClient, never()).prompt();
    }

    @Test
    void rewriteModeParsesJsonAndStripsFence() {
        stubModel("```json\n{\"queries\":[\"  合同解除条款  \"]}\n```");

        QueryRewriteResult result = rewriter.rewrite(request("这个合同能退吗", "rewrite", null));

        assertEquals("rewrite", result.queryMode());
        assertEquals(java.util.List.of("合同解除条款"), result.queries());
        assertFalse(result.fallback());
    }

    @Test
    void multiQueryKeepsOriginalDedupesAndCapsCount() {
        stubModel("{\"queries\":[\"What is SLA?\",\"Alpha\",\"alpha\",\"Beta\",\"Gamma\",\"Delta\"]}");

        QueryRewriteResult result = rewriter.rewrite(request("What is SLA?", "multi_query", 3));

        assertEquals("multi_query", result.queryMode());
        assertEquals(java.util.List.of("What is SLA?", "Alpha", "Beta", "Gamma"), result.queries());
        assertFalse(result.fallback());
    }

    @Test
    void rewriteTruncatesTooLongQuery() {
        stubModel("{\"queries\":[\"" + "长".repeat(1500) + "\"]}");

        QueryRewriteResult result = rewriter.rewrite(request("问题", "rewrite", null));

        assertEquals(1000, result.queries().get(0).length());
        assertFalse(result.fallback());
    }

    @Test
    void invalidJsonOrExceptionFallsBackToOriginal() {
        stubModel("抱歉我无法输出 JSON");

        QueryRewriteResult invalid = rewriter.rewrite(request("原问题", "rewrite", null));

        assertEquals(java.util.List.of("原问题"), invalid.queries());
        assertTrue(invalid.fallback());
        assertEquals("rewrite", invalid.queryMode());
    }

    @Test
    void modelExceptionFallsBack() {
        when(chatClient.prompt().system(anyString()).user(anyString()).options(any()).call().content())
                .thenThrow(new RuntimeException("timeout"));
        QueryRewriteResult error = rewriter.rewrite(request("原问题", "rewrite", null));
        assertTrue(error.fallback());
        assertEquals(java.util.List.of("原问题"), error.queries());
        assertTrue(error.error().contains("timeout"));
    }

    @Test
    void multiQueryWithoutNewVariantsFallsBack() {
        when(chatClient.prompt().system(anyString()).user(anyString()).options(any()).call().content())
                .thenReturn("{\"queries\":[\"原问题\"]}");
        QueryRewriteResult onlyOriginal = rewriter.rewrite(request("原问题", "multi_query", 3));
        assertTrue(onlyOriginal.fallback());
        assertEquals(java.util.List.of("原问题"), onlyOriginal.queries());
    }

    @Test
    void slowModelTimesOutAndFallsBack() {
        when(chatClient.prompt().system(anyString()).user(anyString()).options(any()).call().content())
                .thenAnswer(invocation -> {
                    Thread.sleep(500);
                    return "{\"queries\":[\"慢查询结果\"]}";
                });
        LlmQueryRewriter shortTimeout = new LlmQueryRewriter(chatClient, new ObjectMapper(), 50);

        long start = System.nanoTime();
        QueryRewriteResult result = shortTimeout.rewrite(request("原问题", "rewrite", null));
        long elapsedMs = (System.nanoTime() - start) / 1_000_000;

        assertTrue(result.fallback());
        assertEquals(java.util.List.of("原问题"), result.queries());
        assertTrue(result.error().contains("超时"));
        assertTrue(elapsedMs < 400, "超时应快速回退，实际耗时 " + elapsedMs + "ms");
    }

    private void stubModel(String content) {
        when(chatClient.prompt().system(anyString()).user(anyString()).options(any()).call().content())
                .thenReturn(content);
    }

    private static RetrievalRequest request(String query, String mode, Integer count) {
        RetrievalRequest request = new RetrievalRequest();
        request.setKbId("kb-1");
        request.setQuery(query);
        request.setQueryMode(mode);
        request.setMultiQueryCount(count);
        return request;
    }
}
