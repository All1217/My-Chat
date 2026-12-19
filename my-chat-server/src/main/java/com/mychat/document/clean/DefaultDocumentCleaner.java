package com.mychat.document.clean;

import com.mychat.document.api.BlockType;
import com.mychat.document.api.DocumentBlock;
import com.mychat.document.api.ParsedDocument;
import com.mychat.document.spi.DocumentCleaner;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 保守清洗：空白/控制字符规范化、页码与跨页页眉页脚去重、连续重复块合并。 */
@Component
public class DefaultDocumentCleaner implements DocumentCleaner {

    private static final Pattern PAGE_NO = Pattern.compile(
            "(?i)^\\s*(第\\s*\\d+\\s*页(\\s*[/／]?\\s*共\\s*\\d+\\s*页)?|page\\s+\\d+(\\s+of\\s+\\d+)?|\\d+\\s*/\\s*\\d+)\\s*$");

    @Override
    public ParsedDocument clean(ParsedDocument document) {
        if (document == null) {
            return new ParsedDocument();
        }
        List<DocumentBlock> normalized = new ArrayList<>();
        for (DocumentBlock block : document.getBlocks()) {
            if (block == null) {
                continue;
            }
            String text = normalizeText(block.getText());
            if (text.isEmpty()) {
                continue;
            }
            block.setText(text);
            normalized.add(block);
        }
        Set<Integer> headerFooter = detectRepeatedHeadersFooters(normalized);
        List<DocumentBlock> cleaned = new ArrayList<>();
        String previousText = null;
        int order = 0;
        for (int i = 0; i < normalized.size(); i++) {
            DocumentBlock block = normalized.get(i);
            if (headerFooter.contains(i)) {
                continue;
            }
            if (block.getPageNo() != null && block.getType() == BlockType.PARAGRAPH
                    && PAGE_NO.matcher(block.getText()).matches()) {
                continue;
            }
            if (block.getText().equals(previousText) && block.getType() != BlockType.HEADING) {
                continue;
            }
            block.setOrder(order++);
            cleaned.add(block);
            previousText = block.getText();
        }
        document.setBlocks(cleaned);
        return document;
    }

    /** 规范化空白、不可见字符与控制字符，保留段落/表格换行。 */
    static String normalizeText(String raw) {
        if (raw == null) {
            return "";
        }
        String text = raw.replace('\u00A0', ' ').replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("[\\u200B-\\u200D\\uFEFF]", "")
                .replaceAll("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]", "");
        StringBuilder sb = new StringBuilder();
        boolean lastBlank = false;
        for (String line : text.split("\n", -1)) {
            String trimmed = line.stripTrailing();
            boolean blank = trimmed.isBlank();
            if (blank && lastBlank) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append('\n');
            }
            sb.append(blank ? "" : trimmed);
            lastBlank = blank;
        }
        return sb.toString().trim();
    }

    /** 识别跨多页重复出现在页首/页尾的短行（页眉/页脚）。 */
    private static Set<Integer> detectRepeatedHeadersFooters(List<DocumentBlock> blocks) {
        Map<Integer, List<Integer>> pages = new HashMap<>();
        for (int i = 0; i < blocks.size(); i++) {
            Integer page = blocks.get(i).getPageNo();
            if (page != null) {
                pages.computeIfAbsent(page, k -> new ArrayList<>()).add(i);
            }
        }
        if (pages.size() < 2) {
            return Set.of();
        }
        Map<String, Set<Integer>> textPages = new HashMap<>();
        for (Map.Entry<Integer, List<Integer>> entry : pages.entrySet()) {
            List<Integer> indexes = entry.getValue();
            Set<Integer> edge = new HashSet<>();
            for (int j = 0; j < Math.min(2, indexes.size()); j++) {
                edge.add(indexes.get(j));
                edge.add(indexes.get(indexes.size() - 1 - j));
            }
            for (int idx : edge) {
                String text = blocks.get(idx).getText();
                if (text.length() <= 100 && !text.contains("\n")) {
                    textPages.computeIfAbsent(text, k -> new HashSet<>()).add(entry.getKey());
                }
            }
        }
        Set<Integer> remove = new HashSet<>();
        for (Map.Entry<String, Set<Integer>> entry : textPages.entrySet()) {
            if (entry.getValue().size() < 2) {
                continue;
            }
            String text = entry.getKey();
            for (int i = 0; i < blocks.size(); i++) {
                DocumentBlock block = blocks.get(i);
                if (block.getPageNo() != null && text.equals(block.getText())) {
                    List<Integer> pageIndexes = pages.get(block.getPageNo());
                    int pos = pageIndexes.indexOf(i);
                    if (pos < 2 || pos >= pageIndexes.size() - 2) {
                        remove.add(i);
                    }
                }
            }
        }
        return remove;
    }
}
