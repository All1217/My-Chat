package com.mychat.service.knowledge.impl;

import com.mychat.entity.po.KnowledgeBase;
import com.mychat.mapper.DocumentMetaMapper;
import com.mychat.mapper.KnowledgeBaseMapper;
import com.mychat.service.knowledge.DocumentIngestService;
import com.mychat.service.knowledge.EmbeddingService;
import com.mychat.service.knowledge.api.UpdateKnowledgeBaseCommand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 知识库更新：查询优化参数规范化后写库，非法值拒绝。
 */
class KnowledgeBaseServiceImplTest {

    private KnowledgeBaseMapper knowledgeBaseMapper;
    private KnowledgeBaseServiceImpl service;

    @BeforeEach
    void setUp() {
        knowledgeBaseMapper = mock(KnowledgeBaseMapper.class);
        service = new KnowledgeBaseServiceImpl(
                knowledgeBaseMapper,
                mock(DocumentMetaMapper.class),
                mock(EmbeddingService.class),
                mock(DocumentIngestService.class));
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb-1");
        kb.setName("Java 资料");
        kb.setChunkSize(800);
        kb.setChunkOverlap(0);
        kb.setTopK(5);
        kb.setSimilarityThreshold(0.5);
        kb.setQueryMode("rewrite");
        kb.setMultiQueryCount(3);
        when(knowledgeBaseMapper.selectById("kb-1")).thenReturn(kb);
    }

    @Test
    void updateNormalizesQueryOptions() {
        UpdateKnowledgeBaseCommand command = new UpdateKnowledgeBaseCommand();
        command.setId("kb-1");
        command.setQueryMode(" REWRITE ");
        command.setMultiQueryCount(4);

        service.updateKb(command);

        ArgumentCaptor<KnowledgeBase> captor = ArgumentCaptor.forClass(KnowledgeBase.class);
        verify(knowledgeBaseMapper).updateById(captor.capture());
        assertEquals("rewrite", captor.getValue().getQueryMode());
        assertEquals(4, captor.getValue().getMultiQueryCount());

        UpdateKnowledgeBaseCommand blankMode = new UpdateKnowledgeBaseCommand();
        blankMode.setId("kb-1");
        blankMode.setQueryMode("  ");
        service.updateKb(blankMode);
        verify(knowledgeBaseMapper, org.mockito.Mockito.times(2)).updateById(captor.capture());
        assertEquals("rewrite", captor.getValue().getQueryMode());
    }

    @Test
    void updateRejectsInvalidQueryOptionsBeforeWriting() {
        UpdateKnowledgeBaseCommand badMode = new UpdateKnowledgeBaseCommand();
        badMode.setId("kb-1");
        badMode.setQueryMode("unsupported");

        assertEquals("不支持的查询模式: unsupported",
                assertThrows(IllegalArgumentException.class, () -> service.updateKb(badMode)).getMessage());
        verify(knowledgeBaseMapper, never()).updateById(any(KnowledgeBase.class));

        UpdateKnowledgeBaseCommand badCount = new UpdateKnowledgeBaseCommand();
        badCount.setId("kb-1");
        badCount.setQueryMode("rewrite");
        badCount.setMultiQueryCount(6);
        assertEquals("multiQueryCount 须在 1–5 之间",
                assertThrows(IllegalArgumentException.class, () -> service.updateKb(badCount)).getMessage());
    }

    @Test
    void updateNormalizesHybridOptions() {
        UpdateKnowledgeBaseCommand command = new UpdateKnowledgeBaseCommand();
        command.setId("kb-1");
        command.setHybridEnabled(false);
        command.setHybridFusion(" WEIGHTED_RRF ");
        command.setHybridVectorWeight(0.7);
        command.setHybridKeywordWeight(0.3);
        command.setHybridRrfK(40);
        command.setHybridVectorTopK(12);
        command.setHybridKeywordTopK(8);
        command.setHybridKeywordMinMatch(0.35);

        service.updateKb(command);

        ArgumentCaptor<KnowledgeBase> captor = ArgumentCaptor.forClass(KnowledgeBase.class);
        verify(knowledgeBaseMapper).updateById(captor.capture());
        KnowledgeBase saved = captor.getValue();
        assertEquals(false, saved.getHybridEnabled());
        assertEquals("weighted_rrf", saved.getHybridFusion());
        assertEquals(0.7, saved.getHybridVectorWeight());
        assertEquals(0.3, saved.getHybridKeywordWeight());
        assertEquals(40, saved.getHybridRrfK());
        assertEquals(12, saved.getHybridVectorTopK());
        assertEquals(8, saved.getHybridKeywordTopK());
        assertEquals(0.35, saved.getHybridKeywordMinMatch());
    }

    @Test
    void updateRejectsInvalidHybridOptionsBeforeWriting() {
        UpdateKnowledgeBaseCommand badFusion = new UpdateKnowledgeBaseCommand();
        badFusion.setId("kb-1");
        badFusion.setHybridFusion("linear");
        assertEquals("不支持的融合方式: linear",
                assertThrows(IllegalArgumentException.class, () -> service.updateKb(badFusion)).getMessage());
        verify(knowledgeBaseMapper, never()).updateById(any(KnowledgeBase.class));

        UpdateKnowledgeBaseCommand zeroWeights = new UpdateKnowledgeBaseCommand();
        zeroWeights.setId("kb-1");
        zeroWeights.setHybridFusion("weighted_rrf");
        zeroWeights.setHybridVectorWeight(0.0);
        zeroWeights.setHybridKeywordWeight(0.0);
        assertEquals("hybridVectorWeight 与 hybridKeywordWeight 不能同时为 0",
                assertThrows(IllegalArgumentException.class, () -> service.updateKb(zeroWeights)).getMessage());
    }

    @Test
    void updatePersistsRerankOptionsAndRejectsInvalid() {
        UpdateKnowledgeBaseCommand command = new UpdateKnowledgeBaseCommand();
        command.setId("kb-1");
        command.setRerankEnabled(true);
        command.setRerankCandidateTopK(25);
        command.setRerankScoreThreshold(0.45);

        service.updateKb(command);

        ArgumentCaptor<KnowledgeBase> captor = ArgumentCaptor.forClass(KnowledgeBase.class);
        verify(knowledgeBaseMapper).updateById(captor.capture());
        assertEquals(true, captor.getValue().getRerankEnabled());
        assertEquals(25, captor.getValue().getRerankCandidateTopK());
        assertEquals(0.45, captor.getValue().getRerankScoreThreshold());

        UpdateKnowledgeBaseCommand bad = new UpdateKnowledgeBaseCommand();
        bad.setId("kb-1");
        bad.setRerankCandidateTopK(51);
        assertEquals("rerankCandidateTopK 须在 1–50 之间",
                assertThrows(IllegalArgumentException.class, () -> service.updateKb(bad)).getMessage());
        verify(knowledgeBaseMapper, org.mockito.Mockito.times(1)).updateById(any(KnowledgeBase.class));
    }
}
