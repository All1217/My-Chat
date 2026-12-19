package com.mychat.service.knowledge.impl;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 关键词查询切词：ASCII 词 + CJK bigram，带最小停用词与 LIKE 通配符转义。
 */
public final class KeywordTermExtractor {

    /** 单次关键词检索允许参与匹配的最大词数，避免 SQL 条件过大。 */
    static final int MAX_TERMS = 16;

    private static final Set<String> STOP_WORDS = Set.of(
            "the", "a", "an", "of", "to", "and", "or", "is", "are", "was", "were",
            "how", "what", "why", "when", "where", "which", "can", "could", "do", "does",
            "我们", "你们", "他们", "什么", "怎么", "如何", "多少", "是否", "可以", "一下", "请问");

    /** 过滤含高频虚词的 CJK bigram（如「们的」「的产」「是多」）。 */
    private static final String CJK_STOP_CHARS = "的了是在和与及或就都而吗呢吧啊我你他她它们这那有请";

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
            if (terms.size() >= MAX_TERMS) {
                return terms;
            }
        }
        flushAscii(ascii, terms, seen);
        flushCjk(cjk, terms, seen);
        return terms.size() > MAX_TERMS ? terms.subList(0, MAX_TERMS) : terms;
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

    /** 处理 CJK 片段：单字或重叠 bigram，过滤高频虚词组合。 */
    private static void flushCjk(StringBuilder buffer, List<String> terms, Set<String> seen) {
        if (buffer.length() == 0) {
            return;
        }
        String run = buffer.toString();
        buffer.setLength(0);
        if (run.length() == 1) {
            if (!isCjkStopChar(run.charAt(0))) {
                addTerm(run, terms, seen);
            }
            return;
        }
        for (int i = 0; i + 2 <= run.length(); i++) {
            String bigram = run.substring(i, i + 2);
            if (STOP_WORDS.contains(bigram) || containsCjkStopChar(bigram)) {
                continue;
            }
            addTerm(bigram, terms, seen);
        }
    }

    /** 是否有任一字符属于高频虚词。 */
    private static boolean containsCjkStopChar(String text) {
        for (int i = 0; i < text.length(); i++) {
            if (isCjkStopChar(text.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    /** 是否高频虚词字符。 */
    private static boolean isCjkStopChar(char ch) {
        return CJK_STOP_CHARS.indexOf(ch) >= 0;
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
