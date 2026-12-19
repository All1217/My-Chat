package com.mychat.document.parser;

import com.mychat.document.api.BlockType;
import com.mychat.document.api.DocumentBlock;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.spi.DocumentParser;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** 纯文本与 Markdown 解析器。 */
@Component
public class TextDocumentParser implements DocumentParser {

    @Override
    public String name() {
        return "text";
    }

    @Override
    public boolean supports(DocumentSource source) {
        String lower = source.filename() == null ? "" : source.filename().toLowerCase();
        return lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".markdown")
                || lower.endsWith(".csv") || lower.endsWith(".log");
    }

    /** Markdown 走结构解析，其他纯文本按空行切段落。 */
    @Override
    public ParsedDocument parse(DocumentSource source) {
        String content = new String(source.bytes(), StandardCharsets.UTF_8);
        String lower = source.filename() == null ? "" : source.filename().toLowerCase();
        if (lower.endsWith(".md") || lower.endsWith(".markdown")) {
            return MarkdownBlockParser.parse(content, source.filename());
        }
        ParsedDocument out = new ParsedDocument();
        out.setFilename(source.filename());
        out.getMetadata().setTitle(source.filename());
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        String[] paragraphs = normalized.split("\\n\\s*\\n");
        int order = 0;
        for (String paragraph : paragraphs) {
            if (!paragraph.isBlank()) {
                out.getBlocks().add(new DocumentBlock(BlockType.PARAGRAPH, paragraph.trim(),
                        null, null, null, order++));
            }
        }
        return out;
    }
}
