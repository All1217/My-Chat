package com.mychat.document.parser;

import com.mychat.document.api.BlockType;
import com.mychat.document.api.DocumentBlock;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.spi.DocumentParser;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

/** HTML 结构解析：按标题/段落/列表/表格/代码块转换为统一块。 */
@Component
public class HtmlDocumentParser implements DocumentParser {

    private static final Set<String> BLOCK_TAGS = Set.of(
            "div", "section", "article", "main", "header", "footer", "blockquote");

    @Override
    public String name() {
        return "html";
    }

    @Override
    public boolean supports(DocumentSource source) {
        String lower = source.filename() == null ? "" : source.filename().toLowerCase();
        return lower.endsWith(".html") || lower.endsWith(".htm");
    }

    @Override
    public ParsedDocument parse(DocumentSource source) {
        org.jsoup.nodes.Document html = Jsoup.parse(new String(source.bytes(), StandardCharsets.UTF_8),
                "", org.jsoup.parser.Parser.htmlParser());
        ParsedDocument out = new ParsedDocument();
        out.setFilename(source.filename());
        out.getMetadata().setTitle(html.title() != null && !html.title().isBlank()
                ? html.title() : source.filename());
        int[] order = {0};
        walk(html.body(), out, order);
        return out;
    }

    /** 递归遍历 DOM，遇到语义块标签转为块，其余继续递归。 */
    private static void walk(Element parent, ParsedDocument out, int[] order) {
        for (Node node : parent.childNodes()) {
            if (node instanceof TextNode textNode) {
                String text = textNode.text().trim();
                if (!text.isEmpty()) {
                    out.getBlocks().add(new DocumentBlock(BlockType.PARAGRAPH, text,
                            null, null, null, order[0]++));
                }
                continue;
            }
            if (!(node instanceof Element element)) {
                continue;
            }
            String tag = element.tagName().toLowerCase();
            if (tag.matches("h[1-6]")) {
                add(out, BlockType.HEADING, element.text().trim(), tag.charAt(1) - '0', order);
            } else if ("table".equals(tag)) {
                add(out, BlockType.TABLE, tableToMarkdown(element), null, order);
            } else if ("pre".equals(tag)) {
                add(out, BlockType.CODE, element.wholeText().trim(), null, order);
            } else if ("ul".equals(tag) || "ol".equals(tag)) {
                List<Element> items = element.select("> li");
                String list = items.stream().map(li -> "- " + li.text().trim())
                        .reduce((a, b) -> a + "\n" + b).orElse("");
                add(out, BlockType.LIST, list, null, order);
            } else if ("p".equals(tag)) {
                add(out, BlockType.PARAGRAPH, element.text().trim(), null, order);
            } else if (BLOCK_TAGS.contains(tag) || "body".equals(tag)) {
                walk(element, out, order);
            } else {
                String text = element.text().trim();
                if (!text.isEmpty() && !element.select("table,pre,h1,h2,h3,h4,h5,h6,ul,ol").isEmpty()) {
                    walk(element, out, order);
                } else if (!text.isEmpty()) {
                    add(out, BlockType.PARAGRAPH, text, null, order);
                }
            }
        }
    }

    /** 追加非空块。 */
    private static void add(ParsedDocument out, BlockType type, String text, Integer level, int[] order) {
        if (text != null && !text.isBlank()) {
            out.getBlocks().add(new DocumentBlock(type, text, level, null, null, order[0]++));
        }
    }

    /** 将 HTML 表格转为 Markdown 表格。 */
    static String tableToMarkdown(Element table) {
        List<Element> rows = table.select("tr");
        if (rows.isEmpty()) {
            return "";
        }
        int columns = 0;
        for (Element row : rows) {
            columns = Math.max(columns, row.select("th,td").size());
        }
        if (columns == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int r = 0; r < rows.size(); r++) {
            List<Element> cells = rows.get(r).select("th,td");
            sb.append('|');
            for (int c = 0; c < columns; c++) {
                String cell = c < cells.size() ? cells.get(c).text().replace("|", "\\|").trim() : "";
                sb.append(' ').append(cell).append(" |");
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
