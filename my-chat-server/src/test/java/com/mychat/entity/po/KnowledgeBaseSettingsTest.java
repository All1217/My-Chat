package com.mychat.entity.po;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class KnowledgeBaseSettingsTest {

    @Test
    void validDefaultsPass() {
        assertDoesNotThrow(() -> KnowledgeBaseSettings.validate(800, 0, 5, 0.5));
    }

    @Test
    void overlapMustBeLessThanChunkSize() {
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validate(800, 800, 5, 0.5));
        assertEquals("chunkOverlap 须 ≥ 0 且小于 chunkSize", ex.getMessage());
    }

    @Test
    void topKMustBeInRange() {
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validate(800, 0, 0, 0.5));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validate(800, 0, 21, 0.5));
    }

    @Test
    void applyDefaultsFillsNulls() {
        KnowledgeBase kb = new KnowledgeBase();
        KnowledgeBaseSettings.applyDefaults(kb);
        assertEquals(KnowledgeBaseSettings.DEFAULT_CHUNK_SIZE, kb.getChunkSize());
        assertEquals(KnowledgeBaseSettings.DEFAULT_CHUNK_OVERLAP, kb.getChunkOverlap());
        assertEquals(KnowledgeBaseSettings.DEFAULT_TOP_K, kb.getTopK());
        assertEquals(KnowledgeBaseSettings.DEFAULT_SIMILARITY_THRESHOLD, kb.getSimilarityThreshold());
        assertEquals("rewrite", kb.getQueryMode());
        assertEquals(3, kb.getMultiQueryCount());
        assertEquals(true, kb.getHybridEnabled());
        assertEquals("weighted_rrf", kb.getHybridFusion());
        assertEquals(0.5, kb.getHybridVectorWeight());
        assertEquals(0.5, kb.getHybridKeywordWeight());
        assertEquals(60, kb.getHybridRrfK());
        assertEquals(10, kb.getHybridVectorTopK());
        assertEquals(10, kb.getHybridKeywordTopK());
        assertEquals(0.2, kb.getHybridKeywordMinMatch());
    }

    /** 查询优化参数校验：非法模式与变体数被拒绝。 */
    @Test
    void queryOptionsValidation() {
        assertDoesNotThrow(() -> KnowledgeBaseSettings.validateQueryOptions("multi_query", 5));
        assertEquals("rewrite",
                KnowledgeBaseSettings.validateQueryOptions("  ", 3).wireValue());
        assertEquals("rewrite",
                KnowledgeBaseSettings.validateQueryOptions(" REWRITE ", 3).wireValue());
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validateQueryOptions("bad", 3));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validateQueryOptions("multi_query", 0));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validateQueryOptions("multi_query", 6));
    }

    /** 混合检索参数：默认融合值规范化与范围校验。 */
    @Test
    void hybridOptionsValidation() {
        assertEquals("weighted_rrf",
                KnowledgeBaseSettings.validateHybridOptions("  ", 0.5, 0.5, 60, 10, 10, 0.2));
        assertEquals("rrf",
                KnowledgeBaseSettings.validateHybridOptions(" RRF ", 0.5, 0.5, 60, 10, 10, 0.2));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validateHybridOptions("linear", 0.6, 0.4, 60, 10, 10, 0.2));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validateHybridOptions("weighted_rrf", 0, 0, 60, 10, 10, 0.2));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validateHybridOptions("weighted_rrf", 1.1, 0.4, 60, 10, 10, 0.2));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validateHybridOptions("weighted_rrf", 0.6, 0.4, 0, 10, 10, 0.2));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validateHybridOptions("weighted_rrf", 0.6, 0.4, 60, 51, 10, 0.2));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validateHybridOptions("weighted_rrf", 0.6, 0.4, 60, 10, 0, 0.2));
        assertThrows(IllegalArgumentException.class,
                () -> KnowledgeBaseSettings.validateHybridOptions("weighted_rrf", 0.6, 0.4, 60, 10, 10, 1.1));
    }
}
