package com.mychat.service.knowledge.impl;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 关键词切词：中英混合、CJK bigram、停用词、去重上限与通配符转义。
 */
class KeywordTermExtractorTest {

    @Test
    void mixedChineseEnglishTerms() {
        assertEquals(List.of("sla", "故障", "障响", "响应", "应时", "时间"),
                KeywordTermExtractor.extract("SLA 故障响应时间"));
    }

    @Test
    void filtersStopwordsAndGenericCjkBigrams() {
        assertEquals(List.of("产品", "品的", "sla"),
                KeywordTermExtractor.extract("我们产品的 SLA 是多少"));
        assertEquals(List.of("sla"), KeywordTermExtractor.extract("the SLA"));
    }

    @Test
    void keepsContentWordsContainingFunctionCharacters() {
        assertEquals(List.of("申请"), KeywordTermExtractor.extract("申请"));
        assertEquals(List.of("有效"), KeywordTermExtractor.extract("有效"));
        assertEquals(List.of("了解"), KeywordTermExtractor.extract("了解"));
        assertEquals(List.of("存在", "在感"), KeywordTermExtractor.extract("存在感"));
        assertEquals(List.of("申请"), KeywordTermExtractor.extract("如何申请"));
    }

    @Test
    void nonBmpHanCharactersUseCodePointBigrams() {
        List<String> terms = KeywordTermExtractor.extract("𠀀服务");

        assertEquals(List.of("𠀀服", "服务"), terms);
        assertEquals(2, terms.get(0).codePointCount(0, terms.get(0).length()));
    }

    @Test
    void longChineseTextProducesOverlappingBigrams() {
        List<String> terms = KeywordTermExtractor.extract("Java三大特性封装继承多态");

        assertTrue(terms.contains("java"));
        assertTrue(terms.contains("封装"));
        assertTrue(terms.contains("继承"));
        assertTrue(terms.contains("多态"));
        assertFalse(terms.contains("the"));
    }

    @Test
    void dedupesCaseInsensitiveAndCapsAtMaxTerms() {
        assertEquals(List.of("sla"), KeywordTermExtractor.extract("SLA sla"));
        String many = String.join(" ", java.util.stream.IntStream.range(0, 30)
                .mapToObj(i -> String.format("t%02d", i)).toList());
        assertEquals(KeywordTermExtractor.MAX_TERMS, KeywordTermExtractor.extract(many).size());
    }

    @Test
    void blankAndSingleStopCharProduceNoTerms() {
        assertTrue(KeywordTermExtractor.extract(null).isEmpty());
        assertTrue(KeywordTermExtractor.extract("   ").isEmpty());
        assertTrue(KeywordTermExtractor.extract("的").isEmpty());
        assertEquals(List.of("锁"), KeywordTermExtractor.extract("锁"));
    }

    @Test
    void escapesLikeWildcards() {
        assertEquals("a\\%b\\_c\\\\d", KeywordTermExtractor.escapeLike("a%b_c\\d"));
    }
}
