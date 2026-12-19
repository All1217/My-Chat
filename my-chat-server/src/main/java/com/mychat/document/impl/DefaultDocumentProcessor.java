package com.mychat.document.impl;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.config.DocumentProcessingProperties;
import com.mychat.document.api.BlockType;
import com.mychat.document.api.ChunkStrategy;
import com.mychat.document.api.DocumentBlock;
import com.mychat.document.api.DocumentProcessingRequest;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ParseMode;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.api.ProcessedChunk;
import com.mychat.document.api.ProcessedDocument;
import com.mychat.document.api.ProcessingProfile;
import com.mychat.document.clean.DefaultDocumentCleaner;
import com.mychat.document.chunk.StructureAwareChunker;
import com.mychat.document.chunk.TokenWindowChunker;
import com.mychat.document.enrich.LlmDocumentEnricher;
import com.mychat.document.parser.DoclingHttpParser;
import com.mychat.document.parser.DocxDocumentParser;
import com.mychat.document.parser.HtmlDocumentParser;
import com.mychat.document.parser.PdfDocumentParser;
import com.mychat.document.parser.TextDocumentParser;
import com.mychat.document.parser.XlsxDocumentParser;
import com.mychat.document.spi.DocumentChunker;
import com.mychat.document.spi.DocumentEnricher;
import com.mychat.document.spi.DocumentParser;
import com.mychat.document.spi.DocumentProcessor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 默认文档处理流水线：解析（可回退）→ 清洗 → 可选切分 → 可选 LLM 增强 → 上下文/块输出。
 */
@Slf4j
@Component
public class DefaultDocumentProcessor implements DocumentProcessor {

    private final DefaultDocumentCleaner cleaner;
    private final TokenWindowChunker tokenChunker;
    private final StructureAwareChunker structureChunker;
    private final DocumentEnricher enricher;
    private final DocumentParser textParser;
    private final DocumentParser htmlParser;
    private final DocumentParser docxParser;
    private final DocumentParser xlsxParser;
    private final DocumentParser pdfParser;
    private final DoclingHttpParser doclingParser;

    public DefaultDocumentProcessor(DefaultDocumentCleaner cleaner,
                                    TokenWindowChunker tokenChunker,
                                    StructureAwareChunker structureChunker,
                                    DocumentEnricher enricher,
                                    DocumentProcessingProperties properties,
                                    org.springframework.web.client.RestClient.Builder builder,
                                    ObjectMapper objectMapper) {
        this.cleaner = cleaner;
        this.tokenChunker = tokenChunker;
        this.structureChunker = structureChunker;
        this.enricher = enricher;
        this.textParser = new TextDocumentParser();
        this.htmlParser = new HtmlDocumentParser();
        this.docxParser = new DocxDocumentParser();
        this.xlsxParser = new XlsxDocumentParser();
        this.pdfParser = new PdfDocumentParser();
        this.doclingParser = new DoclingHttpParser(properties, builder, objectMapper);
    }

    @Override
    public ProcessedDocument process(DocumentProcessingRequest request) {
        if (request == null || request.source() == null) {
            throw new IllegalArgumentException("文档处理请求不能为空");
        }
        ProcessingProfile profile = request.profile();
        DocumentSource source = request.source();
        ParsedDocument parsed = parseWithFallback(source, profile);
        parsed = cleaner.clean(parsed);
        if (parsed.getBlocks().isEmpty()) {
            throw new IllegalArgumentException("未能从文档提取有效内容"
                    + (parsed.getWarnings().isEmpty() ? "" : "：" + String.join("；", parsed.getWarnings())));
        }
        if (profile.parseMode() == ParseMode.BASIC) {
            flattenBasic(parsed);
        }
        ProcessedDocument out = new ProcessedDocument();
        out.setDocumentId(request.documentId());
        out.setFilename(source.filename());
        out.setProcessedAt(Instant.now());
        out.setProfile(profile);
        out.setBlocks(parsed.getBlocks());
        out.setMetadata(parsed.getMetadata());
        out.setContextText(renderContext(parsed.getBlocks()));
        out.setWarnings(new ArrayList<>(parsed.getWarnings()));
        if (request.chunkRequired()) {
            DocumentChunker chunker = profile.chunkStrategy() == ChunkStrategy.TOKEN
                    ? tokenChunker : structureChunker;
            List<ProcessedChunk> chunks = new ArrayList<>(chunker.chunk(parsed, profile));
            enricher.enrich(parsed, chunks, profile);
            for (int i = 0; i < chunks.size(); i++) {
                chunks.get(i).setIndex(i);
            }
            out.setChunks(chunks);
            out.setWarnings(new ArrayList<>(parsed.getWarnings()));
            log.info("文档处理完成 documentId={} filename={} parseMode={} chunkStrategy={} chunks={} warnings={}",
                    request.documentId(), source.filename(), profile.parseMode().code(),
                    profile.chunkStrategy().code(), chunks.size(), out.getWarnings().size());
        }
        return out;
    }

    /** 按 parseMode/扩展名解析；external 未配置或失败回退内置解析并记录 warning。 */
    private ParsedDocument parseWithFallback(DocumentSource source, ProcessingProfile profile) {
        if (profile.parseMode() == ParseMode.EXTERNAL) {
            if (!doclingParser.configured()) {
                ParsedDocument parsed = parseBuiltin(source);
                parsed.getWarnings().add("external 解析未配置 Docling 端点，已回退内置结构化解析");
                return parsed;
            }
            try {
                return doclingParser.parse(source);
            } catch (Exception exception) {
                ParsedDocument parsed = parseBuiltin(source);
                parsed.getWarnings().add("Docling 解析失败（" + exception.getClass().getSimpleName()
                        + "），已回退内置结构化解析");
                return parsed;
            }
        }
        return parseBuiltin(source);
    }

    /** 按扩展名选择内置解析器；未知类型按纯文本处理。 */
    private ParsedDocument parseBuiltin(DocumentSource source) {
        try {
            DocumentParser parser = selectParser(source);
            ParsedDocument parsed = parser.parse(source);
            if (parsed.getFilename() == null) {
                parsed.setFilename(source.filename());
            }
            return parsed;
        } catch (RuntimeException exception) {
            throw exception;
        } catch (Exception exception) {
            throw new IllegalArgumentException("文档解析失败：" + exception.getMessage(), exception);
        }
    }

    /** 根据文件名选择内置解析器。 */
    private DocumentParser selectParser(DocumentSource source) {
        String lower = source.filename() == null ? "" : source.filename().toLowerCase();
        if (lower.endsWith(".pdf")) {
            return pdfParser;
        }
        if (lower.endsWith(".docx")) {
            return docxParser;
        }
        if (lower.endsWith(".xlsx")) {
            return xlsxParser;
        }
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            return htmlParser;
        }
        return textParser;
    }

    /** basic 模式把结构块压平为段落，作为兼容降级路径。 */
    private static void flattenBasic(ParsedDocument parsed) {
        for (DocumentBlock block : parsed.getBlocks()) {
            block.setType(BlockType.PARAGRAPH);
            block.setHeadingLevel(null);
        }
    }

    /** 聊天/展示用上下文文本：标题保留 Markdown 层级，其余保留文本/表格/代码换行。 */
    private static String renderContext(List<DocumentBlock> blocks) {
        StringBuilder sb = new StringBuilder();
        for (DocumentBlock block : blocks) {
            if (block.getText() == null || block.getText().isBlank()) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append("\n\n");
            }
            if (block.getType() == BlockType.HEADING) {
                int level = block.getHeadingLevel() == null ? 1 : Math.max(1, Math.min(6, block.getHeadingLevel()));
                sb.append("#".repeat(level)).append(' ');
            }
            sb.append(block.getText());
        }
        return sb.toString().trim();
    }
}
