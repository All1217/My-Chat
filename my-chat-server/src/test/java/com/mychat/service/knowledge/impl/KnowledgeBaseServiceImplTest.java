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
}
