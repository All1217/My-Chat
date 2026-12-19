package com.mychat.document.enrich;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.config.DocumentProcessingProperties;
import com.mychat.document.api.BlockType;
import com.mychat.document.api.DocumentBlock;
import com.mychat.document.api.LlmChunkMode;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.api.ProcessedChunk;
import com.mychat.document.api.ProcessingProfile;
import com.mychat.document.api.ParseMode;
import com.mychat.document.api.ChunkStrategy;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** LLM 增强：文档级与逐块组合调用、embeddingText 拼装与失败降级。 */
class LlmDocumentEnricherTest {

    @Test
    void enrichesDocumentAndChunkInTwoCalls() {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenReturn("{\"title\":\"合同\",\"summary\":\"合同摘要\",\"tags\":[\"合同\"],"
                                + "\"businessFields\":{\"编号\":\"HT-1\"}}",
                        "{\"summary\":\"切片摘要\",\"context\":\"解除条款上下文\"}");
        DocumentProcessingProperties properties = new DocumentProcessingProperties();
        LlmDocumentEnricher enricher = new LlmDocumentEnricher(chatClient, new ObjectMapper(), properties);
        ParsedDocument parsed = new ParsedDocument();
        parsed.setFilename("contract.md");
        parsed.getBlocks().add(new DocumentBlock(BlockType.HEADING, "解除条款", 2, null, null, 0));
        parsed.getBlocks().add(new DocumentBlock(BlockType.PARAGRAPH, "可提前 30 天解除。", null, null, null, 1));
        ProcessedChunk chunk = new ProcessedChunk();
        chunk.setText("可提前 30 天解除。");
        chunk.setEmbeddingText("【章节】\n解除条款\n\n可提前 30 天解除。");
        chunk.setSectionPath("解除条款");
        ProcessingProfile profile = new ProcessingProfile(ParseMode.STRUCTURED,
                ChunkStrategy.STRUCTURE, 200, 20, true, LlmChunkMode.SUMMARY_CONTEXTUAL,
                "抽取合同编号");

        enricher.enrich(parsed, List.of(chunk), profile);

        assertEquals("合同", parsed.getMetadata().getTitle());
        assertEquals("合同摘要", parsed.getMetadata().getSummary());
        assertEquals(List.of("合同"), parsed.getMetadata().getTags());
        assertEquals("HT-1", parsed.getMetadata().getBusinessFields().get("编号"));
        assertEquals("切片摘要", chunk.getSummary());
        assertEquals("解除条款上下文", chunk.getContextPrefix());
        assertTrue(chunk.getEmbeddingText().startsWith("【上下文】\n解除条款上下文"));
        assertTrue(chunk.getEmbeddingText().contains("【摘要】\n切片摘要"));
        assertTrue(chunk.getEmbeddingText().contains("可提前 30 天解除。"));
        assertTrue(parsed.getWarnings().isEmpty());
    }

    @Test
    void llmFailureDegradesWithWarningAndOriginalTextKept() {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        when(chatClient.prompt().system(anyString()).user(anyString()).call().content())
                .thenThrow(new RuntimeException("model down"));
        LlmDocumentEnricher enricher = new LlmDocumentEnricher(chatClient, new ObjectMapper(),
                new DocumentProcessingProperties());
        ParsedDocument parsed = new ParsedDocument();
        parsed.setFilename("a.md");
        ProcessedChunk chunk = new ProcessedChunk();
        chunk.setText("原文");
        chunk.setEmbeddingText("【章节】\nA\n\n原文");
        ProcessingProfile profile = new ProcessingProfile(ParseMode.STRUCTURED,
                ChunkStrategy.STRUCTURE, 200, 20, true, LlmChunkMode.SUMMARY, null);

        enricher.enrich(parsed, List.of(chunk), profile);

        assertEquals("原文", chunk.getText());
        assertEquals("【章节】\nA\n\n原文", chunk.getEmbeddingText());
        assertTrue(parsed.getWarnings().size() >= 2);
    }

    @Test
    void llmDocumentDisabledSkipsBothDocumentAndChunkCalls() {
        ChatClient chatClient = mock(ChatClient.class, RETURNS_DEEP_STUBS);
        LlmDocumentEnricher enricher = new LlmDocumentEnricher(chatClient, new ObjectMapper(),
                new DocumentProcessingProperties());
        ParsedDocument parsed = new ParsedDocument();
        parsed.setFilename("arc-chapter010.md");
        ProcessedChunk chunk = new ProcessedChunk();
        chunk.setText("原文");
        chunk.setEmbeddingText("原文");
        // llmChunkMode 仍为 summary（默认值），但总开关关闭时不得逐块调用 LLM
        ProcessingProfile profile = new ProcessingProfile(ParseMode.STRUCTURED,
                ChunkStrategy.STRUCTURE, 200, 20, false, LlmChunkMode.SUMMARY, null);

        enricher.enrich(parsed, List.of(chunk), profile);

        verifyNoInteractions(chatClient);
        assertEquals("原文", chunk.getEmbeddingText());
        assertTrue(parsed.getWarnings().isEmpty());
    }
}
