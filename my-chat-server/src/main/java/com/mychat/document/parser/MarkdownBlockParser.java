package com.mychat.document.parser;

import com.mychat.document.api.BlockType;
import com.mychat.document.api.DocumentBlock;
import com.mychat.document.api.ParsedDocument;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 轻量 Markdown 结构解析：识别标题、代码块、表格、列表与段落，不引入额外依赖。
 */
public final class MarkdownBlockParser {

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern LIST_ITEM = Pattern.compile("^\\s*([-*+]|\\d+\\.)\\s+(.*)$");
    private static final Pattern TABLE_SEP = Pattern.compile("^\\s*\\|?\\s*:?-{3,}.*$");

    private MarkdownBlockParser() {
    }

    /** 解析 Markdown 文本为有序块，并尝试把首个标题写入 metadata.title。 */
    public static ParsedDocument parse(String markdown, String filename) {
        ParsedDocument out = new ParsedDocument();
        out.setFilename(filename);
        String[] lines = (markdown == null ? "" : markdown).replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        List<String> paragraph = new ArrayList<>();
        int order = 0;
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.startsWith("```")) {
                order = flushParagraph(out, paragraph, order);
                StringBuilder code = new StringBuilder();
                i++;
                while (i < lines.length && !lines[i].trim().startsWith("```")) {
                    if (code.length() > 0) {
                        code.append('\n');
                    }
                    code.append(lines[i]);
                    i++;
                }
                i++;
                if (code.length() > 0) {
                    add(out, BlockType.CODE, code.toString(), null, order++);
                }
                continue;
            }
            Matcher heading = HEADING.matcher(trimmed);
            if (heading.matches()) {
                order = flushParagraph(out, paragraph, order);
                String title = heading.group(2).trim();
                add(out, BlockType.HEADING, title, heading.group(1).length(), order++);
                if (out.getMetadata().getTitle() == null && !title.isEmpty()) {
                    out.getMetadata().setTitle(title);
                }
                i++;
                continue;
            }
            if (isTableStart(lines, i)) {
                order = flushParagraph(out, paragraph, order);
                List<String> rows = new ArrayList<>();
                while (i < lines.length && lines[i].contains("|") && !lines[i].trim().isEmpty()) {
                    rows.add(lines[i].trim());
                    i++;
                }
                add(out, BlockType.TABLE, String.join("\n", rows), null, order++);
                continue;
            }
            if (LIST_ITEM.matcher(line).matches()) {
                order = flushParagraph(out, paragraph, order);
                StringBuilder list = new StringBuilder();
                while (i < lines.length && LIST_ITEM.matcher(lines[i]).matches()) {
                    if (list.length() > 0) {
                        list.append('\n');
                    }
                    list.append(lines[i].trim());
                    i++;
                }
                add(out, BlockType.LIST, list.toString(), null, order++);
                continue;
            }
            if (trimmed.isEmpty()) {
                order = flushParagraph(out, paragraph, order);
            } else {
                paragraph.add(line);
            }
            i++;
        }
        flushParagraph(out, paragraph, order);
        if (out.getMetadata().getTitle() == null) {
            out.getMetadata().setTitle(filename);
        }
        return out;
    }

    /** 判断当前行与下一行是否构成 Markdown 表格起始。 */
    private static boolean isTableStart(String[] lines, int i) {
        return i + 1 < lines.length && lines[i].contains("|")
                && TABLE_SEP.matcher(lines[i + 1]).matches()
                && lines[i + 1].matches("^\\s*\\|?\\s*:?-.*");
    }

    /** 刷出累计的段落缓冲。 */
    private static int flushParagraph(ParsedDocument out, List<String> paragraph, int order) {
        if (!paragraph.isEmpty()) {
            add(out, BlockType.PARAGRAPH, String.join("\n", paragraph).trim(), null, order++);
            paragraph.clear();
        }
        return order;
    }

    /** 追加非空块。 */
    private static void add(ParsedDocument out, BlockType type, String text, Integer level, int order) {
        if (text == null || text.isBlank()) {
            return;
        }
        out.getBlocks().add(new DocumentBlock(type, text, level, null, null, order));
    }
}
