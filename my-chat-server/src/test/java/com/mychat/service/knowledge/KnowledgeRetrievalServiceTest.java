package com.mychat.service.knowledge;

import com.mychat.entity.po.DocumentMeta;
import com.mychat.entity.po.KnowledgeBase;
import com.mychat.mapper.DocumentMetaMapper;
import com.mychat.mapper.KnowledgeBaseMapper;
import com.mychat.service.knowledge.api.KbScope;
import com.mychat.service.knowledge.api.RagContext;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.api.RerankResult;
import com.mychat.service.knowledge.api.RetrieveTestCommand;
import com.mychat.service.knowledge.api.RetrieveTestResponse;
import com.mychat.service.knowledge.api.spi.RetrievalPipeline;
import com.mychat.service.knowledge.impl.DefaultRetrievalPipeline;
import com.mychat.service.knowledge.impl.RagContextRenderer;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 召回测试参数、hit 映射，以及 kbScope 目录/向量分流。
 */
class KnowledgeRetrievalServiceTest {

    private KnowledgeBaseMapper knowledgeBaseMapper;
    private DocumentMetaMapper documentMetaMapper;
    private VectorStore vectorStore;
    private KnowledgeRetrievalService service;

    /** LambdaQueryWrapper 需要登记 DocumentMeta 表信息。 */
    @BeforeAll
    static void initMybatisPlusTableInfo() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, DocumentMeta.class);
    }

    @BeforeEach
    void setUp() {
        knowledgeBaseMapper = mock(KnowledgeBaseMapper.class);
        documentMetaMapper = mock(DocumentMetaMapper.class);
        vectorStore = mock(VectorStore.class);
        service = new KnowledgeRetrievalService(knowledgeBaseMapper, documentMetaMapper, vectorStore);
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb-1");
        kb.setName("面试资料");
        kb.setTopK(5);
        kb.setSimilarityThreshold(0.5);
        kb.setHybridEnabled(false);
        when(knowledgeBaseMapper.selectById("kb-1")).thenReturn(kb);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of());
        when(documentMetaMapper.selectList(any())).thenReturn(List.of());
    }

    /** 默认使用知识库已存 topK / 阈值，并带 kbId 过滤。 */
    @Test
    void retrieveTestUsesKbSettingsAndFilter() {
        RetrieveTestCommand req = new RetrieveTestCommand();
        req.setKbId("kb-1");
        req.setQuery("Java 三大特性");

        service.retrieveTest(req);

        SearchRequest captured = captureSearch();
        assertEquals("Java 三大特性", captured.getQuery());
        assertEquals(5, captured.getTopK());
        assertEquals(0.5, captured.getSimilarityThreshold());
        assertTrue(String.valueOf(captured.getFilterExpression()).contains("kb-1"));
    }

    /** 请求里的 topK / 阈值只作用于本次检索。 */
    @Test
    void retrieveTestOverridesTopKAndThreshold() {
        RetrieveTestCommand req = new RetrieveTestCommand();
        req.setKbId("kb-1");
        req.setQuery("封装");
        req.setTopK(3);
        req.setSimilarityThreshold(0.2);

        service.retrieveTest(req);

        SearchRequest captured = captureSearch();
        assertEquals(3, captured.getTopK());
        assertEquals(0.2, captured.getSimilarityThreshold());
        verify(knowledgeBaseMapper).selectById("kb-1");
    }

    /** 召回测试默认读取知识库查询模式，并支持单次覆盖。 */
    @Test
    void retrieveTestUsesKbQueryOptionsAndAllowsOverride() {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb-1");
        kb.setTopK(5);
        kb.setSimilarityThreshold(0.5);
        kb.setQueryMode("multi_query");
        kb.setMultiQueryCount(2);
        when(knowledgeBaseMapper.selectById("kb-1")).thenReturn(kb);
        RetrieveTestCommand req = new RetrieveTestCommand();
        req.setKbId("kb-1");
        req.setQuery("封装");

        RetrieveTestResponse resp = service.retrieveTest(req);

        assertEquals("multi_query", resp.getQueryMode());
        assertEquals(2, resp.getMultiQueryCount());
        assertEquals(List.of("封装"), resp.getEffectiveQueries());
        assertFalse(resp.isRewriteFallback());

        req.setQueryMode("off");
        req.setMultiQueryCount(4);
        RetrieveTestResponse overridden = service.retrieveTest(req);
        assertEquals("off", overridden.getQueryMode());
        assertEquals(4, overridden.getMultiQueryCount());
    }

    /** 非法查询模式与变体数在召回测试入口被拒绝。 */
    @Test
    void retrieveTestRejectsInvalidQueryOptions() {
        RetrieveTestCommand badMode = new RetrieveTestCommand();
        badMode.setKbId("kb-1");
        badMode.setQuery("封装");
        badMode.setQueryMode("unknown");
        assertEquals("不支持的查询模式: unknown",
                assertThrows(IllegalArgumentException.class, () -> service.retrieveTest(badMode)).getMessage());

        RetrieveTestCommand badCount = new RetrieveTestCommand();
        badCount.setKbId("kb-1");
        badCount.setQuery("封装");
        badCount.setMultiQueryCount(6);
        assertEquals("multiQueryCount 须在 1–5 之间",
                assertThrows(IllegalArgumentException.class, () -> service.retrieveTest(badCount)).getMessage());
    }

    /** 召回测试默认读取知识库混合配置并支持单次覆盖；覆盖关闭时按纯向量候选 topK。 */
    @Test
    void retrieveTestUsesKbHybridDefaultsAndAllowsOverride() {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb-1");
        kb.setTopK(5);
        kb.setSimilarityThreshold(0.5);
        kb.setHybridEnabled(true);
        kb.setHybridFusion("rrf");
        kb.setHybridVectorWeight(0.7);
        kb.setHybridKeywordWeight(0.3);
        kb.setHybridRrfK(40);
        kb.setHybridVectorTopK(8);
        kb.setHybridKeywordTopK(6);
        kb.setHybridKeywordMinMatch(0.4);
        when(knowledgeBaseMapper.selectById("kb-1")).thenReturn(kb);
        RetrieveTestCommand req = new RetrieveTestCommand();
        req.setKbId("kb-1");
        req.setQuery("SLA 响应时间");

        RetrieveTestResponse resp = service.retrieveTest(req);

        assertTrue(resp.isHybridEnabled());
        assertEquals("rrf", resp.getHybridFusion());
        assertEquals(0.7, resp.getHybridVectorWeight(), 1e-9);
        assertEquals(0.3, resp.getHybridKeywordWeight(), 1e-9);
        assertEquals(40, resp.getHybridRrfK());
        assertEquals(8, resp.getHybridVectorTopK());
        assertEquals(6, resp.getHybridKeywordTopK());
        assertEquals(0.4, resp.getHybridKeywordMinMatch(), 1e-9);
        assertEquals(List.of("vector", "keyword"), resp.getRetrievalChannels());

        req.setHybridEnabled(false);
        req.setHybridVectorTopK(7);
        RetrieveTestResponse vectorOnly = service.retrieveTest(req);
        assertFalse(vectorOnly.isHybridEnabled());
        assertEquals(List.of("vector"), vectorOnly.getRetrievalChannels());
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore, times(2)).similaritySearch(captor.capture());
        assertEquals(8, captor.getAllValues().get(0).getTopK());
        assertEquals(5, captor.getAllValues().get(1).getTopK());
    }

    /** 非法混合参数在校验入口被拒绝。 */
    @Test
    void retrieveTestRejectsInvalidHybridOptions() {
        RetrieveTestCommand badFusion = new RetrieveTestCommand();
        badFusion.setKbId("kb-1");
        badFusion.setQuery("SLA");
        badFusion.setHybridFusion("linear");
        assertEquals("不支持的融合方式: linear",
                assertThrows(IllegalArgumentException.class, () -> service.retrieveTest(badFusion)).getMessage());

        RetrieveTestCommand badWeights = new RetrieveTestCommand();
        badWeights.setKbId("kb-1");
        badWeights.setQuery("SLA");
        badWeights.setHybridVectorWeight(0.0);
        badWeights.setHybridKeywordWeight(0.0);
        assertEquals("hybridVectorWeight 与 hybridKeywordWeight 不能同时为 0",
                assertThrows(IllegalArgumentException.class, () -> service.retrieveTest(badWeights)).getMessage());

        RetrieveTestCommand badTopK = new RetrieveTestCommand();
        badTopK.setKbId("kb-1");
        badTopK.setQuery("SLA");
        badTopK.setHybridKeywordTopK(51);
        assertEquals("hybridKeywordTopK 须在 1–50 之间",
                assertThrows(IllegalArgumentException.class, () -> service.retrieveTest(badTopK)).getMessage());
    }

    /** 召回测试读取知识库精排配置、支持单次覆盖并校验范围。 */
    @Test
    void retrieveTestUsesKbRerankOptionsAndAllowsOverride() {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb-1");
        kb.setTopK(5);
        kb.setSimilarityThreshold(0.5);
        kb.setHybridEnabled(false);
        kb.setRerankEnabled(true);
        kb.setRerankCandidateTopK(25);
        kb.setRerankScoreThreshold(0.3);
        when(knowledgeBaseMapper.selectById("kb-1")).thenReturn(kb);
        RetrieveTestCommand req = new RetrieveTestCommand();
        req.setKbId("kb-1");
        req.setQuery("SLA 响应时间");

        RetrieveTestResponse resp = service.retrieveTest(req);

        assertTrue(resp.isRerankEnabled());
        assertEquals(25, resp.getRerankCandidateTopK());
        assertEquals(0.3, resp.getRerankScoreThreshold(), 1e-9);
        assertFalse(resp.isRerankFallback());
        assertEquals(25, captureSearch().getTopK());

        req.setRerankEnabled(false);
        req.setRerankCandidateTopK(10);
        RetrieveTestResponse disabled = service.retrieveTest(req);
        assertFalse(disabled.isRerankEnabled());
        assertEquals(10, disabled.getRerankCandidateTopK());
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore, times(2)).similaritySearch(captor.capture());
        assertEquals(25, captor.getAllValues().get(0).getTopK());
        assertEquals(5, captor.getAllValues().get(1).getTopK());
    }

    @Test
    void retrieveTestRejectsInvalidRerankOptions() {
        RetrieveTestCommand badPool = new RetrieveTestCommand();
        badPool.setKbId("kb-1");
        badPool.setQuery("SLA");
        badPool.setRerankCandidateTopK(51);
        assertEquals("rerankCandidateTopK 须在 1–50 之间",
                assertThrows(IllegalArgumentException.class, () -> service.retrieveTest(badPool)).getMessage());

        RetrieveTestCommand badThreshold = new RetrieveTestCommand();
        badThreshold.setKbId("kb-1");
        badThreshold.setQuery("SLA");
        badThreshold.setRerankScoreThreshold(1.2);
        assertEquals("rerankScoreThreshold 须在 0–1 之间",
                assertThrows(IllegalArgumentException.class, () -> service.retrieveTest(badThreshold)).getMessage());
    }

    /** 聊天上下文装配读取知识库混合配置并传给检索流水线。 */
    @Test
    void buildRagContextPassesKbHybridOptionsToPipeline() {
        RetrievalPipeline pipeline = mock(RetrievalPipeline.class);
        KnowledgeRetrievalService custom = new KnowledgeRetrievalService(
                knowledgeBaseMapper, documentMetaMapper, pipeline, new RagContextRenderer());
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb-1");
        kb.setName("面试资料");
        kb.setTopK(5);
        kb.setSimilarityThreshold(0.5);
        kb.setHybridEnabled(true);
        kb.setHybridFusion("weighted_rrf");
        kb.setHybridVectorWeight(0.8);
        kb.setHybridKeywordWeight(0.2);
        kb.setHybridRrfK(30);
        kb.setHybridVectorTopK(9);
        kb.setHybridKeywordTopK(7);
        kb.setHybridKeywordMinMatch(0.3);
        when(knowledgeBaseMapper.selectById("kb-1")).thenReturn(kb);
        RetrievalHit hit = new RetrievalHit();
        hit.setChunkId("c1");
        hit.setText("SLA");
        RetrievalResult result = new RetrievalResult();
        result.setHits(new java.util.ArrayList<>(List.of(hit)));
        when(pipeline.retrieve(any(RetrievalRequest.class))).thenReturn(result);

        RagContext ctx = custom.buildRagContext("kb-1", "SLA 响应时间");

        ArgumentCaptor<RetrievalRequest> captor = ArgumentCaptor.forClass(RetrievalRequest.class);
        verify(pipeline).retrieve(captor.capture());
        RetrievalRequest request = captor.getValue();
        assertTrue(request.getHybridEnabled());
        assertEquals("weighted_rrf", request.getHybridFusion());
        assertEquals(0.8, request.getHybridVectorWeight(), 1e-9);
        assertEquals(0.2, request.getHybridKeywordWeight(), 1e-9);
        assertEquals(30, request.getHybridRrfK());
        assertEquals(9, request.getHybridVectorTopK());
        assertEquals(7, request.getHybridKeywordTopK());
        assertEquals(0.3, request.getHybridKeywordMinMatch(), 1e-9);
        assertTrue(ctx.promptBlock().contains("SLA"));
    }

    /** 命中片段映射文件名与分数；有 original/summary 时分开返回。 */
    @Test
    void retrieveTestMapsHitsPreferOriginalAndSummary() {
        Map<String, Object> meta = new HashMap<>();
        meta.put("filename", "Java基础.md");
        meta.put("documentId", "doc-1");
        meta.put("score", 0.91);
        meta.put("summary", "本节讲封装。");
        meta.put("original", "封装把细节藏起来");
        Document doc = new Document("seg-1", "【摘要】\n本节讲封装。\n\n【原文】\n封装把细节藏起来", meta);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc));

        RetrieveTestCommand req = new RetrieveTestCommand();
        req.setKbId("kb-1");
        req.setQuery("封装");
        RetrieveTestResponse resp = service.retrieveTest(req);

        RetrievalHit hit = resp.getHits().get(0);
        assertEquals("封装把细节藏起来", hit.getText());
        assertEquals("本节讲封装。", hit.getSummary());
        assertEquals("Java基础.md", hit.getFilename());
        assertEquals("doc-1", hit.getDocumentId());
        assertEquals(0.91, hit.getScore());
    }

    @Test
    void retrieveTestRejectsEmptyQuery() {
        RetrieveTestCommand req = new RetrieveTestCommand();
        req.setKbId("kb-1");
        req.setQuery("   ");
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class, () -> service.retrieveTest(req));
        assertEquals("query 不能为空", ex.getMessage());
    }

    @Test
    void retrieveTestRejectsMissingKb() {
        RetrieveTestCommand req = new RetrieveTestCommand();
        req.setKbId("missing");
        req.setQuery("hello");
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class, () -> service.retrieveTest(req));
        assertEquals("知识库不存在", ex.getMessage());
    }

    /** kbScope=catalog 不走向量，只注入目录；问句含「总体」也不再靠关键词分流。 */
    @Test
    void catalogScopeUsesCatalogNotVector() {
        DocumentMeta doc = new DocumentMeta();
        doc.setId("doc-java");
        doc.setFilename("Java基础.md");
        doc.setChunkCount(12);
        doc.setStatus(DocumentMeta.STATUS_READY);
        when(documentMetaMapper.selectList(any())).thenReturn(List.of(doc));

        RagContext ctx =
                service.buildRagContext("kb-1", "这个知识库总体而言讲了些什么？", KbScope.CATALOG);

        assertTrue(ctx.catalogUsed());
        assertEquals(0, ctx.chunkHits());
        assertTrue(ctx.promptBlock().contains("文档目录"));
        assertTrue(ctx.promptBlock().contains("Java基础.md"));
        assertTrue(ctx.promptBlock().contains("禁止根据下列条目声称"));
        assertEquals(1, ctx.citations().size());
        assertEquals("Java基础.md", ctx.citations().get(0).getFilename());
        assertEquals("doc-java", ctx.citations().get(0).getDocumentId());
        assertEquals(RetrievalHit.KIND_CATALOG, ctx.citations().get(0).getKind());
        verify(vectorStore, never()).similaritySearch(any(SearchRequest.class));
    }

    /** kbScope=vector 时，含「总体」的具体问仍走向量检索。 */
    @Test
    void vectorScopeWithOverviewWordingStillSearches() {
        service.buildRagContext("kb-1", "计算机基础总体会涉及哪些方面", KbScope.VECTOR);
        verify(vectorStore).similaritySearch(any(SearchRequest.class));
    }

    /** 具体问 0 hit 且有就绪文档时改用目录。 */
    @Test
    void emptyHitsFallBackToCatalog() {
        DocumentMeta doc = new DocumentMeta();
        doc.setId("doc-cs");
        doc.setFilename("计算机基础.pdf");
        doc.setChunkCount(8);
        when(documentMetaMapper.selectList(any())).thenReturn(List.of(doc));

        RagContext ctx = service.buildRagContext("kb-1", "量子纠缠");

        assertTrue(ctx.catalogUsed());
        assertTrue(ctx.promptBlock().contains("计算机基础.pdf"));
        assertTrue(ctx.promptBlock().contains("未检索到足够相似"));
        assertEquals(1, ctx.citations().size());
        assertEquals("计算机基础.pdf", ctx.citations().get(0).getFilename());
        assertEquals(RetrievalHit.KIND_CATALOG, ctx.citations().get(0).getKind());
        verify(vectorStore).similaritySearch(any(SearchRequest.class));
    }

    /** 向量命中填入 citations，正文截到 200 字。 */
    @Test
    void vectorHitsFillChunkCitationsAndTruncateText() {
        Map<String, Object> meta = new HashMap<>();
        meta.put("filename", "Java基础.md");
        meta.put("documentId", "doc-1");
        meta.put("score", 0.91);
        meta.put("original", "甲".repeat(250));
        Document doc = new Document("seg-1", "body", meta);
        when(vectorStore.similaritySearch(any(SearchRequest.class))).thenReturn(List.of(doc));

        RagContext ctx = service.buildRagContext("kb-1", "Java 封装");

        assertFalse(ctx.catalogUsed());
        assertEquals(1, ctx.chunkHits());
        assertEquals(1, ctx.citations().size());
        RetrievalHit c = ctx.citations().get(0);
        assertEquals("Java基础.md", c.getFilename());
        assertEquals("doc-1", c.getDocumentId());
        assertEquals(RetrievalHit.KIND_CHUNK, c.getKind());
        assertEquals(0.91, c.getScore());
        assertEquals(KnowledgeRetrievalService.CITATION_SNIPPET_MAX_CHARS, c.getText().length());
    }

    /** 未绑定知识库时 citations 为空，不伪造文件名。 */
    @Test
    void emptyKbIdYieldsEmptyCitations() {
        RagContext ctx = service.buildRagContext(" ", "hello");
        assertTrue(ctx.citations().isEmpty());
    }

    /** 结构化检索入口当前只支持向量，catalog 范围需明确拒绝而非静默走向量。 */
    @Test
    void retrieveRejectsCatalogScope() {
        RetrievalRequest req = new RetrievalRequest();
        req.setKbId("kb-1");
        req.setQuery("封装");
        req.setScope(KbScope.CATALOG);

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class, () -> service.retrieve(req));
        assertEquals("暂不支持检索范围: catalog", ex.getMessage());
    }

    /** 检索流水线自身也需校验必填项，避免 SPI 直接调用产生非法过滤表达式。 */
    @Test
    void retrievalPipelineRejectsBlankKbAndQuery() {
        DefaultRetrievalPipeline pipeline = new DefaultRetrievalPipeline(
                req -> List.of(),
                (req, candidates) -> new RerankResult(candidates, false, null, null));
        RetrievalRequest noKb = new RetrievalRequest();
        noKb.setQuery("封装");
        IllegalArgumentException kbEx = assertThrows(
                IllegalArgumentException.class, () -> pipeline.retrieve(noKb));
        assertEquals("必须绑定知识库", kbEx.getMessage());

        RetrievalRequest noQuery = new RetrievalRequest();
        noQuery.setKbId("kb-1");
        IllegalArgumentException queryEx = assertThrows(
                IllegalArgumentException.class, () -> pipeline.retrieve(noQuery));
        assertEquals("query 不能为空", queryEx.getMessage());
    }

    private SearchRequest captureSearch() {
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(vectorStore).similaritySearch(captor.capture());
        return captor.getValue();
    }
}
