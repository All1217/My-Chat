package com.mychat.document.parser;

import com.mychat.document.api.BlockType;
import com.mychat.document.api.DocumentBlock;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.spi.DocumentParser;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** DOCX 解析：按正文顺序保留标题、列表、段落与表格。 */
@Component
public class DocxDocumentParser implements DocumentParser {

    private static final Pattern HEADING_STYLE = Pattern.compile("(?i)^(heading|标题)\\s*([1-6])$");

    @Override
    public String name() {
        return "docx";
    }

    @Override
    public boolean supports(DocumentSource source) {
        String lower = source.filename() == null ? "" : source.filename().toLowerCase();
        return lower.endsWith(".docx");
    }

    @Override
    public ParsedDocument parse(DocumentSource source) throws Exception {
        ParsedDocument out = new ParsedDocument();
        out.setFilename(source.filename());
        out.getMetadata().setTitle(source.filename());
        try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(source.bytes()))) {
            int order = 0;
            for (IBodyElement element : doc.getBodyElements()) {
                if (element instanceof XWPFParagraph paragraph) {
                    String text = paragraph.getText() == null ? "" : paragraph.getText().trim();
                    if (text.isEmpty()) {
                        continue;
                    }
                    String style = paragraph.getStyle() == null ? "" : paragraph.getStyle().trim();
                    Matcher matcher = HEADING_STYLE.matcher(style);
                    if (matcher.matches()) {
                        int level = Integer.parseInt(matcher.group(2));
                        out.getBlocks().add(new DocumentBlock(BlockType.HEADING, text,
                                level, null, null, order++));
                        if (out.getMetadata().getTitle() == null || out.getBlocks().size() == 1) {
                            out.getMetadata().setTitle(text);
                        }
                    } else if (style.toLowerCase().contains("list")) {
                        out.getBlocks().add(new DocumentBlock(BlockType.LIST, text,
                                null, null, null, order++));
                    } else {
                        out.getBlocks().add(new DocumentBlock(BlockType.PARAGRAPH, text,
                                null, null, null, order++));
                    }
                } else if (element instanceof XWPFTable table) {
                    String markdown = tableToMarkdown(table);
                    if (!markdown.isBlank()) {
                        out.getBlocks().add(new DocumentBlock(BlockType.TABLE, markdown,
                                null, null, null, order++));
                    }
                }
            }
        }
        return out;
    }

    /** POI 表格转 Markdown；保留空单元格与列数。 */
    static String tableToMarkdown(XWPFTable table) {
        List<XWPFTableRow> rows = table.getRows();
        if (rows.isEmpty()) {
            return "";
        }
        int columns = 0;
        for (XWPFTableRow row : rows) {
            columns = Math.max(columns, row.getTableCells().size());
        }
        if (columns == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < rows.size(); r++) {
            List<XWPFTableCell> cells = rows.get(r).getTableCells();
            sb.append('|');
            for (int c = 0; c < columns; c++) {
                String text = c < cells.size() ? cells.get(c).getText() : "";
                sb.append(' ').append(text == null ? "" : text.replace("|", "\\|").replace('\n', ' ').trim())
                        .append(" |");
            }
            sb.append('\n');
            if (r == 0) {
                sb.append('|');
                for (int c = 0; c < columns; c++) {
                    sb.append(" --- |");
                }
                sb.append('\n');
            }
        }
        return sb.toString().trim();
    }
}
