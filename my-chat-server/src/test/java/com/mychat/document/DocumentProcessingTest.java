package com.mychat.document;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.config.DocumentProcessingProperties;
import com.mychat.document.api.BlockType;
import com.mychat.document.api.ChunkStrategy;
import com.mychat.document.api.DocumentProcessingRequest;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.LlmChunkMode;
import com.mychat.document.api.ParseMode;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.api.ProcessedChunk;
import com.mychat.document.api.ProcessedDocument;
import com.mychat.document.api.ProcessingProfile;
import com.mychat.document.clean.DefaultDocumentCleaner;
import com.mychat.document.chunk.StructureAwareChunker;
import com.mychat.document.chunk.TokenWindowChunker;
import com.mychat.document.impl.DefaultDocumentProcessor;
import com.mychat.document.parser.HtmlDocumentParser;
import com.mychat.document.parser.MarkdownBlockParser;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 文档处理主链路：结构解析、清洗、结构切分、聊天 profile 与 external 回退。 */
class DocumentProcessingTest {

    @Test
    void markdownStructureAndChunkingPreserveSectionAndTable() {
        ParsedDocument parsed = MarkdownBlockParser.parse("""
                # 合同
                ## 解除条款
                用户可提前 30 天通知解除合同。
                | 项目 | 内容 |
                | --- | --- |
                | 期限 | 30 天 |
                """, "contract.md");
        parsed = new DefaultDocumentCleaner().clean(parsed);
        ProcessingProfile profile = new ProcessingProfile(ParseMode.STRUCTURED,
                ChunkStrategy.STRUCTURE, 200, 20, false, LlmChunkMode.OFF, null);
        List<ProcessedChunk> chunks = new StructureAwareChunker().chunk(parsed, profile);
        assertEquals(2, chunks.size());
        assertEquals("合同 > 解除条款", chunks.get(0).getSectionPath());
        assertTrue(chunks.get(0).getEmbeddingText().contains("【章节】"));
        assertEquals("TABLE", chunks.get(1).getChunkType());
        assertTrue(chunks.get(1).getEmbeddingText().contains("| 期限 | 30 天 |"));
        assertFalse(chunks.get(0).getText().contains("【章节】"));
    }

    @Test
    void cleanerRemovesRepeatedPageHeadersAndPageNumbers() {
        ParsedDocument parsed = new ParsedDocument();
        parsed.setFilename("a.pdf");
        parsed.getBlocks().add(block("内部资料", 1, 0));
        parsed.getBlocks().add(block("第一页正文", 1, 1));
        parsed.getBlocks().add(block("第 1 页 共 2 页", 1, 2));
        parsed.getBlocks().add(block("内部资料", 2, 3));
        parsed.getBlocks().add(block("第二页正文", 2, 4));
        parsed.getBlocks().add(block("第 2 页 共 2 页", 2, 5));
        ParsedDocument cleaned = new DefaultDocumentCleaner().clean(parsed);
        assertEquals(2, cleaned.getBlocks().size());
        assertEquals("第一页正文", cleaned.getBlocks().get(0).getText());
        assertEquals("第二页正文", cleaned.getBlocks().get(1).getText());
    }

    @Test
    void htmlParserPreservesHeadingAndTable() throws Exception {
        ParsedDocument parsed = new HtmlDocumentParser().parse(new DocumentSource("a.html",
                "<h2>退款</h2><p>7 天</p><table><tr><th>类型</th><th>期限</th></tr>"
                        .concat("<tr><td>年付</td><td>30 天</td></tr></table>")
                        .getBytes(StandardCharsets.UTF_8)));
        assertTrue(parsed.getBlocks().stream().anyMatch(b -> b.getType() == BlockType.HEADING
                && b.getHeadingLevel() == 2 && "退款".equals(b.getText())));
        assertTrue(parsed.getBlocks().stream().anyMatch(b -> b.getType() == BlockType.TABLE
                && b.getText().contains("| 年付 | 30 天 |")));
    }

    @Test
    void tokenChunkerMatchesLegacyWindowShape() {
        ParsedDocument parsed = new ParsedDocument();
        parsed.getBlocks().add(block("知识库切分测试内容。".repeat(30), null, 0));
        ProcessingProfile profile = new ProcessingProfile(ParseMode.STRUCTURED,
                ChunkStrategy.TOKEN, 20, 5, false, LlmChunkMode.OFF, null);
        List<ProcessedChunk> chunks = new TokenWindowChunker().chunk(parsed, profile);
        assertTrue(chunks.size() > 1);
        assertTrue(chunks.stream().allMatch(c -> c.getText().length() > 0));
    }

    @Test
    void chatProfileReturnsStructuredContextWithoutChunksOrLlm() {
        DefaultDocumentProcessor processor = processor();
        ProcessedDocument doc = processor.process(new DocumentProcessingRequest("doc-1", null,
                new DocumentSource("note.md", "# 标题\n\n正文内容".getBytes(StandardCharsets.UTF_8)),
                ProcessingProfile.chatProfile(), false));
        assertTrue(doc.getContextText().contains("# 标题"));
        assertTrue(doc.getContextText().contains("正文内容"));
        assertTrue(doc.getChunks().isEmpty());
        assertTrue(doc.getWarnings().isEmpty());
    }

    @Test
    void externalModeWithoutEndpointFallsBackWithWarning() {
        DefaultDocumentProcessor processor = processor();
        ProcessingProfile profile = new ProcessingProfile(ParseMode.EXTERNAL, ChunkStrategy.STRUCTURE,
                200, 20, false, LlmChunkMode.OFF, null);
        ProcessedDocument doc = processor.process(new DocumentProcessingRequest("doc-2", "kb-1",
                new DocumentSource("a.md", "# 标题\n\n正文".getBytes(StandardCharsets.UTF_8)),
                profile, true));
        assertFalse(doc.getChunks().isEmpty());
        assertTrue(doc.getWarnings().stream().anyMatch(w -> w.contains("回退内置结构化解析")));
    }

    private static DefaultDocumentProcessor processor() {
        DocumentProcessingProperties properties = new DocumentProcessingProperties();
        return new DefaultDocumentProcessor(new DefaultDocumentCleaner(), new TokenWindowChunker(),
                new StructureAwareChunker(), (parsed, chunks, profile) -> { },
                properties, RestClient.builder(), new ObjectMapper());
    }

    private static com.mychat.document.api.DocumentBlock block(String text, Integer page, int order) {
        return new com.mychat.document.api.DocumentBlock(BlockType.PARAGRAPH, text, null, null, page, order);
    }
}
