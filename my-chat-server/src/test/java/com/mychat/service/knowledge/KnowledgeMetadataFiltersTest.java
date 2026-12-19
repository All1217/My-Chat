package com.mychat.service.knowledge;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** metadata 过滤白名单：仅支持安全字符集的 arc；构造向量过滤表达式。 */
class KnowledgeMetadataFiltersTest {

    @Test
    void acceptsSingleArcAndBuildsVectorExpression() {
        KnowledgeMetadataFilters.validate(Map.of("arc", "chapter010"));
        assertEquals(List.of("chapter010"), KnowledgeMetadataFilters.arcValues(Map.of("arc", "chapter010")));
        assertEquals("arc == 'chapter010'",
                KnowledgeMetadataFilters.vectorExpression(Map.of("arc", "chapter010")));
        assertEquals("(arc == 'chapter010' || arc == 'ALL')",
                KnowledgeMetadataFilters.vectorExpression(Map.of("arc", List.of("chapter010", "ALL"))));
        assertNull(KnowledgeMetadataFilters.vectorExpression(null));
    }

    @Test
    void rejectsUnsupportedKeyOrUnsafeArcValue() {
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeMetadataFilters.validate(Map.of("foo", "bar")));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeMetadataFilters.validate(Map.of("arc", "chapter010' OR 1=1")));
    }
}
