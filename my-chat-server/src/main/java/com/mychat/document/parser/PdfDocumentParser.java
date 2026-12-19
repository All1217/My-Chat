package com.mychat.document.parser;

import com.mychat.document.api.BlockType;
import com.mychat.document.api.DocumentBlock;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.spi.DocumentParser;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/** PDF 解析：按页抽取文本并保留页码；不做 OCR，扫描件产生 warning。 */
@Component
public class PdfDocumentParser implements DocumentParser {

    @Override
    public String name() {
        return "pdf";
    }

    @Override
    public boolean supports(DocumentSource source) {
        String lower = source.filename() == null ? "" : source.filename().toLowerCase();
        return lower.endsWith(".pdf");
    }

    @Override
    public ParsedDocument parse(DocumentSource source) throws Exception {
        ParsedDocument out = new ParsedDocument();
        out.setFilename(source.filename());
        out.getMetadata().setTitle(source.filename());
        try (PDDocument document = PDDocument.load(source.bytes())) {
            int order = 0;
            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setSortByPosition(true);
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = stripper.getText(document);
                if (pageText == null || pageText.isBlank()) {
                    continue;
                }
                String[] paragraphs = pageText.replace("\r\n", "\n").replace('\r', '\n')
                        .split("\\n\\s*\\n");
                for (String paragraph : paragraphs) {
                    String text = paragraph.trim();
                    if (!text.isEmpty()) {
                        out.getBlocks().add(new DocumentBlock(BlockType.PARAGRAPH, text,
                                null, null, page, order++));
                    }
                }
            }
            if (out.getBlocks().isEmpty()) {
                out.getWarnings().add("未能从 PDF 提取有效文本（扫描件可能需要启用外部高保真解析或 OCR）");
            }
        }
        return out;
    }
}
