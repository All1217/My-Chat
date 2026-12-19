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
        assertEquals(false, kb.getRerankEnabled());
        assertEquals(20, kb.getRerankCandidateTopK());
        assertEquals(0.0, kb.getRerankScoreThreshold());
        assertEquals("structured", kb.getParseMode());
        assertEquals("structure", kb.getChunkStrategy());
        assertEquals(false, kb.getLlmDocumentEnabled());
        assertEquals("summary", kb.getLlmChunkMode());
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

    /** 精排参数：候选池 1–50，分数阈值 0–1。 */
    @Test
    void rerankOptionsValidation() {
        assertDoesNotThrow(() -> KnowledgeBaseSettings.validateRerankOptions(1, 0));
        assertDoesNotThrow(() -> KnowledgeBaseSettings.validateRerankOptions(50, 1));
        assertEquals("rerankCandidateTopK 须在 1–50 之间",
                assertThrows(IllegalArgumentException.class,
                        () -> KnowledgeBaseSettings.validateRerankOptions(0, 0)).getMessage());
        assertEquals("rerankCandidateTopK 须在 1–50 之间",
                assertThrows(IllegalArgumentException.class,
                        () -> KnowledgeBaseSettings.validateRerankOptions(51, 0)).getMessage());
        assertEquals("rerankScoreThreshold 须在 0–1 之间",
                assertThrows(IllegalArgumentException.class,
                        () -> KnowledgeBaseSettings.validateRerankOptions(20, 1.1)).getMessage());
    }

    /** 文档处理策略枚举与提示词长度校验。 */
    @Test
    void processingOptionsValidation() {
        KnowledgeBase kb = new KnowledgeBase();
        KnowledgeBaseSettings.applyDefaults(kb);
        kb.setLlmPrompt("合同业务");
        KnowledgeBaseSettings.validateProcessingOptions(kb);
        assertEquals("合同业务", kb.getLlmPrompt());
        kb.setParseMode("magic");
        assertEquals("parseMode 仅支持 basic / structured / external",
                assertThrows(IllegalArgumentException.class,
                        () -> KnowledgeBaseSettings.validateProcessingOptions(kb)).getMessage());
        kb.setParseMode("structured");
        kb.setChunkStrategy("semantic");
        assertEquals("chunkStrategy 仅支持 token / structure",
                assertThrows(IllegalArgumentException.class,
                        () -> KnowledgeBaseSettings.validateProcessingOptions(kb)).getMessage());
        kb.setChunkStrategy("structure");
        kb.setLlmChunkMode("ragas");
        assertEquals("llmChunkMode 仅支持 off / summary / contextual / summary_contextual",
                assertThrows(IllegalArgumentException.class,
                        () -> KnowledgeBaseSettings.validateProcessingOptions(kb)).getMessage());
        kb.setLlmChunkMode("summary");
        kb.setLlmPrompt("x".repeat(KnowledgeBaseSettings.MAX_LLM_PROMPT_CHARS + 1));
        assertEquals("llmPrompt 长度不能超过 2000 字符",
                assertThrows(IllegalArgumentException.class,
                        () -> KnowledgeBaseSettings.validateProcessingOptions(kb)).getMessage());
    }
}
