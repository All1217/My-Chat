package com.mychat.service.knowledge.impl;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 关键词查询切词：ASCII 词 + CJK 重叠 bigram，带停用短语、Unicode 码点处理与 LIKE 通配符转义。
 */
public final class KeywordTermExtractor {

    /** 单次关键词检索允许参与匹配的最大词数，避免 SQL 条件过大。 */
    static final int MAX_TERMS = 16;

    private static final Set<String> STOP_WORDS = Set.of(
            "the", "a", "an", "of", "to", "and", "or", "in", "for", "on", "with", "at", "by",
            "from", "as", "this", "that", "it", "be", "not", "is", "are", "was", "were",
            "how", "what", "why", "when", "where", "which", "can", "could", "do", "does",
            "我们", "你们", "他们", "什么", "怎么", "如何", "多少", "是否", "可以", "一下", "请问");

    /** 多字虚词/疑问短语：先按分隔符处理，避免产生跨越停用词的垃圾 bigram。 */
    private static final List<String> CJK_STOP_PHRASES = List.of(
            "为什么", "如何", "怎么", "怎样", "什么", "哪些", "哪个", "多少", "是否", "可以",
            "请问", "我们", "你们", "他们", "一下");

    /** 仅当整个 CJK 片段只剩单个虚词时忽略，避免误杀「了解」「有效」「申请」等正常词。 */
    private static final Set<String> CJK_SINGLE_STOP = Set.of("的", "了", "是", "吗", "呢", "吧", "啊", "呀", "哦", "嗯");

    private KeywordTermExtractor() {
    }

    /**
     * 从 query 提取关键词：ASCII 字母数字词（长度 ≥ 2）与 CJK 单字/重叠 bigram。
     */
    public static List<String> extract(String query) {
        if (query == null || query.isBlank()) {
            return List.of();
        }
        String normalized = Normalizer.normalize(query, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).trim();
        // 先移除多字停用短语并保留分隔，避免「何申」「么申」等跨词 bigram
        for (String phrase : CJK_STOP_PHRASES) {
            normalized = normalized.replace(phrase, " ");
        }
        List<String> terms = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        StringBuilder ascii = new StringBuilder();
        StringBuilder cjk = new StringBuilder();
        for (int i = 0; i < normalized.length(); ) {
            int codePoint = normalized.codePointAt(i);
            i += Character.charCount(codePoint);
            boolean isAsciiAlnum = (codePoint >= 'a' && codePoint <= 'z')
                    || (codePoint >= '0' && codePoint <= '9');
            boolean isHan = Character.UnicodeScript.of(codePoint) == Character.UnicodeScript.HAN;
            if (isAsciiAlnum) {
                flushCjk(cjk, terms, seen);
                ascii.appendCodePoint(codePoint);
            } else if (isHan) {
                flushAscii(ascii, terms, seen);
                cjk.appendCodePoint(codePoint);
            } else {
                flushAscii(ascii, terms, seen);
                flushCjk(cjk, terms, seen);
            }
        }
        flushAscii(ascii, terms, seen);
        flushCjk(cjk, terms, seen);
        return terms;
    }

    /** 转义 LIKE 通配符，配合 SQL 的 ESCAPE '\' 使用。 */
    public static String escapeLike(String term) {
        if (term == null) {
            return "";
        }
        return term.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    /** 处理 ASCII 词块：长度 ≥ 2 且非停用词才保留。 */
    private static void flushAscii(StringBuilder buffer, List<String> terms, Set<String> seen) {
        if (buffer.length() == 0) {
            return;
        }
        String token = buffer.toString();
        buffer.setLength(0);
        if (token.length() >= 2 && !STOP_WORDS.contains(token)) {
            addTerm(token, terms, seen);
        }
    }

    /** 处理 CJK 片段：按 Unicode 码点生成单字/重叠 bigram，避免非 BMP 代理对截断。 */
    private static void flushCjk(StringBuilder buffer, List<String> terms, Set<String> seen) {
        if (buffer.length() == 0) {
            return;
        }
        String run = buffer.toString();
        buffer.setLength(0);
        List<String> chars = new ArrayList<>();
        run.codePoints().mapToObj(Character::toString).forEach(chars::add);
        if (chars.size() == 1) {
            String single = chars.get(0);
            if (!CJK_SINGLE_STOP.contains(single)) {
                addTerm(single, terms, seen);
            }
            return;
        }
        for (int i = 0; i + 2 <= chars.size(); i++) {
            String bigram = chars.get(i) + chars.get(i + 1);
            if (STOP_WORDS.contains(bigram)) {
                continue;
            }
            addTerm(bigram, terms, seen);
        }
    }

    /** 去重保序添加，超过上限忽略。 */
    private static void addTerm(String term, List<String> terms, Set<String> seen) {
        if (terms.size() >= MAX_TERMS) {
            return;
        }
        if (seen.add(term)) {
            terms.add(term);
        }
    }
}
