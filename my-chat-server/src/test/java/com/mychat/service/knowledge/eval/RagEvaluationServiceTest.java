package com.mychat.service.knowledge.eval;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.entity.po.AsyncJob;
import com.mychat.entity.po.DocumentChunk;
import com.mychat.entity.po.DocumentMeta;
import com.mychat.entity.po.KnowledgeBase;
import com.mychat.entity.po.RagEvalCase;
import com.mychat.entity.po.RagEvalCaseResult;
import com.mychat.entity.po.RagEvalRun;
import com.mychat.job.AsyncJobService;
import com.mychat.mapper.AsyncJobMapper;
import com.mychat.mapper.DocumentChunkMapper;
import com.mychat.mapper.DocumentMetaMapper;
import com.mychat.mapper.KnowledgeBaseMapper;
import com.mychat.mapper.RagEvalCaseMapper;
import com.mychat.mapper.RagEvalCaseResultMapper;
import com.mychat.mapper.RagEvalRunMapper;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.config.RerankProperties;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RagEvalCaseExportView;
import com.mychat.service.knowledge.api.RagEvalCaseImportCommand;
import com.mychat.service.knowledge.api.RagEvalCaseImportItem;
import com.mychat.service.knowledge.api.RagEvalCaseView;
import com.mychat.service.knowledge.api.RagEvalExpectedChunk;
import com.mychat.service.knowledge.api.RagEvalImportResultView;
import com.mychat.service.knowledge.api.RagEvalRunCompareView;
import com.mychat.service.knowledge.api.RagEvalRunDetailView;
import com.mychat.service.knowledge.api.RagEvalRunSummaryView;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.api.SaveRagEvalCaseCommand;
import com.mychat.service.knowledge.api.StartRagEvalRunCommand;
import com.mychat.vo.AsyncJobVO;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import com.baomidou.mybatisplus.annotation.TableName;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 评估服务：用例校验/导入导出、运行提交与执行、对比与过期回收。
 */
class RagEvaluationServiceTest {

    private RagEvalCaseMapper caseMapper;
    private RagEvalRunMapper runMapper;
    private RagEvalCaseResultMapper resultMapper;
    private KnowledgeBaseMapper knowledgeBaseMapper;
    private DocumentChunkMapper documentChunkMapper;
    private DocumentMetaMapper documentMetaMapper;
    private KnowledgeFacade knowledgeFacade;
    private AsyncJobMapper asyncJobMapper;
    private AsyncJobService asyncJobService;
    private RagEvaluationService service;

    /** 无 Spring 时登记实体元数据，供 LambdaQueryWrapper 使用。 */
    @BeforeAll
    static void initTableInfo() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, RagEvalCase.class);
        TableInfoHelper.initTableInfo(assistant, RagEvalRun.class);
        TableInfoHelper.initTableInfo(assistant, RagEvalCaseResult.class);
        TableInfoHelper.initTableInfo(assistant, AsyncJob.class);
    }

    @BeforeEach
    void setUp() {
        caseMapper = mock(RagEvalCaseMapper.class);
        runMapper = mock(RagEvalRunMapper.class);
        resultMapper = mock(RagEvalCaseResultMapper.class);
        knowledgeBaseMapper = mock(KnowledgeBaseMapper.class);
        documentChunkMapper = mock(DocumentChunkMapper.class);
        documentMetaMapper = mock(DocumentMetaMapper.class);
        knowledgeFacade = mock(KnowledgeFacade.class);
        asyncJobMapper = mock(AsyncJobMapper.class);
        asyncJobService = mock(AsyncJobService.class);
        service = new RagEvaluationService(
                caseMapper, runMapper, resultMapper, knowledgeBaseMapper,
                documentChunkMapper, documentMetaMapper, knowledgeFacade,
                asyncJobMapper, asyncJobService, new ObjectMapper(), new RerankProperties());
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb-1");
        kb.setName("Java 资料");
        kb.setTopK(5);
        kb.setSimilarityThreshold(0.5);
        when(knowledgeBaseMapper.selectById("kb-1")).thenReturn(kb);
    }

    /** JSONB 字段依赖 MyBatis-Plus autoResultMap 在 SELECT 时应用 TypeHandler。 */
    @Test
    void jsonbEntitiesEnableAutoResultMap() {
        assertTrue(RagEvalCase.class.getAnnotation(TableName.class).autoResultMap());
        assertTrue(RagEvalRun.class.getAnnotation(TableName.class).autoResultMap());
        assertTrue(RagEvalCaseResult.class.getAnnotation(TableName.class).autoResultMap());
    }

    /** 新增用例：校验并回填 chunk 元数据。 */
    @Test
    void createCaseNormalizesExpectedChunks() {
        DocumentChunk chunk = chunk("chunk-1", "doc-1", "kb-1", 2);
        DocumentMeta meta = new DocumentMeta();
        meta.setId("doc-1");
        meta.setFilename("java.md");
        when(documentChunkMapper.selectById("chunk-1")).thenReturn(chunk);
        when(documentMetaMapper.selectById("doc-1")).thenReturn(meta);
        SaveRagEvalCaseCommand command = new SaveRagEvalCaseCommand();
        command.setKbId("kb-1");
        command.setQuery("  封装是什么？ ");
        command.setGroundTruthAnswer("隐藏实现细节");
        RagEvalExpectedChunk input = new RagEvalExpectedChunk();
        input.setChunkId("chunk-1");
        command.setExpectedChunks(List.of(input));

        RagEvalCaseView view = service.createCase(command);

        assertEquals("kb-1", view.getKbId());
        assertEquals("封装是什么？", view.getQuery());
        assertEquals(1, view.getExpectedChunks().size());
        RagEvalExpectedChunk normalized = view.getExpectedChunks().get(0);
        assertEquals("chunk-1", normalized.getChunkId());
        assertEquals("doc-1", normalized.getDocumentId());
        assertEquals("java.md", normalized.getFilename());
        assertEquals(2, normalized.getPosition());
        ArgumentCaptor<RagEvalCase> captor = ArgumentCaptor.forClass(RagEvalCase.class);
        verify(caseMapper).insert(captor.capture());
        assertNotNull(captor.getValue().getExpectedChunks());
        assertFalse(captor.getValue().getExpectedChunks().isEmpty());
    }

    /** 非法用例：空 query / 空期望 / 外来 chunk / 重复 chunk 均拒绝。 */
    @Test
    void createCaseRejectsInvalidInputs() {
        SaveRagEvalCaseCommand blankQuery = new SaveRagEvalCaseCommand();
        blankQuery.setKbId("kb-1");
        blankQuery.setQuery(" ");
        assertEquals("query 不能为空",
                assertThrows(IllegalArgumentException.class, () -> service.createCase(blankQuery)).getMessage());

        SaveRagEvalCaseCommand emptyChunks = new SaveRagEvalCaseCommand();
        emptyChunks.setKbId("kb-1");
        emptyChunks.setQuery("问题");
        emptyChunks.setExpectedChunks(List.of());
        assertEquals("期望 chunk 不能为空",
                assertThrows(IllegalArgumentException.class, () -> service.createCase(emptyChunks)).getMessage());

        DocumentChunk foreign = chunk("chunk-x", "doc-x", "kb-other", 0);
        when(documentChunkMapper.selectById("chunk-x")).thenReturn(foreign);
        SaveRagEvalCaseCommand foreignCmd = new SaveRagEvalCaseCommand();
        foreignCmd.setKbId("kb-1");
        foreignCmd.setQuery("问题");
        RagEvalExpectedChunk ref = new RagEvalExpectedChunk();
        ref.setChunkId("chunk-x");
        foreignCmd.setExpectedChunks(List.of(ref));
        assertEquals("期望 chunk 不存在或不属于该知识库: chunk-x",
                assertThrows(IllegalArgumentException.class, () -> service.createCase(foreignCmd)).getMessage());
        verify(caseMapper, never()).insert(any(RagEvalCase.class));
    }

    /** 导入：任一条非法整体拒绝，不产生部分写入。 */
    @Test
    void importCasesRejectsAllWhenAnyInvalid() {
        RagEvalCaseImportItem valid = item("有效问题", "chunk-1");
        RagEvalCaseImportItem invalid = item("非法问题", "chunk-missing");
        when(documentChunkMapper.selectById("chunk-1")).thenReturn(chunk("chunk-1", "doc-1", "kb-1", 0));
        when(documentMetaMapper.selectById("doc-1")).thenReturn(null);
        when(documentChunkMapper.selectById("chunk-missing")).thenReturn(null);
        RagEvalCaseImportCommand command = new RagEvalCaseImportCommand();
        command.setKbId("kb-1");
        command.setCases(List.of(valid, invalid));

        assertThrows(IllegalArgumentException.class, () -> service.importCases(command));
        verify(caseMapper, never()).insert(any(RagEvalCase.class));
    }

    /** 导出结构与用例内容一致；导入成功返回数量。 */
    @Test
    void exportAndImportCases() {
        RagEvalCase row = new RagEvalCase();
        row.setId("case-1");
        row.setKbId("kb-1");
        row.setQuery("问题");
        row.setGroundTruthAnswer("答案");
        Map<String, Object> expected = new HashMap<>();
        expected.put("chunkId", "chunk-1");
        expected.put("documentId", "doc-1");
        expected.put("filename", "java.md");
        expected.put("position", 0);
        row.setExpectedChunks(new ArrayList<>(List.of(expected)));
        when(caseMapper.selectList(any())).thenReturn(List.of(row));

        RagEvalCaseExportView export = service.exportCases("kb-1");
        assertEquals("kb-1", export.getKbId());
        assertEquals("Java 资料", export.getKbName());
        assertEquals(RagRetrievalMetrics.VERSION, export.getMetricVersion());
        assertEquals(1, export.getCases().size());
        assertEquals("chunk-1", export.getCases().get(0).getExpectedChunks().get(0).getChunkId());

        when(documentChunkMapper.selectById("chunk-1")).thenReturn(chunk("chunk-1", "doc-1", "kb-1", 0));
        RagEvalCaseImportCommand importCommand = new RagEvalCaseImportCommand();
        importCommand.setKbId("kb-1");
        importCommand.setCases(export.getCases());
        RagEvalImportResultView result = service.importCases(importCommand);
        assertEquals(1, result.getImported());
        verify(caseMapper, times(1)).insert(any(RagEvalCase.class));
    }

    /** 启动运行：校验用例非空、无进行中运行，落 PENDING 并提交异步任务。 */
    @Test
    void startRunCreatesPendingRunAndSubmitsJob() {
        when(caseMapper.selectCount(any())).thenReturn(2L);
        when(runMapper.selectList(any())).thenReturn(List.of());
        AsyncJobVO job = new AsyncJobVO();
        job.setId("job-1");
        when(asyncJobService.submit(eq("rag_eval_run"), anyString(), anyString(), eq("{}")))
                .thenReturn(job);
        StartRagEvalRunCommand command = new StartRagEvalRunCommand();
        command.setKbId("kb-1");
        command.setTopK(8);
        command.setSimilarityThreshold(0.3);

        RagEvalRunSummaryView view = service.startRun(command);

        assertEquals("PENDING", view.getStatus());
        assertEquals("job-1", view.getJobId());
        assertEquals(8, view.getTopK());
        assertEquals(0.3, view.getSimilarityThreshold(), 1e-9);
        assertEquals(2, view.getCaseCount());
        ArgumentCaptor<RagEvalRun> runCaptor = ArgumentCaptor.forClass(RagEvalRun.class);
        verify(runMapper).insert(runCaptor.capture());
        Map<String, Object> snapshot = runCaptor.getValue().getConfigSnapshot();
        assertEquals(8, snapshot.get("topK"));
        assertEquals(0.3, snapshot.get("similarityThreshold"));
        assertEquals(RagRetrievalMetrics.VERSION, snapshot.get("metricVersion"));
        assertEquals("rewrite", snapshot.get("queryMode"));
        assertEquals(3, snapshot.get("multiQueryCount"));
        assertEquals("rewrite", view.getQueryMode());
        assertEquals(3, view.getMultiQueryCount());
        assertEquals(0, view.getQueryFallbackCount());
        assertEquals(0, view.getKeywordFallbackCount());
        verify(runMapper).update(isNull(), any());
    }

    /** 启动运行可覆盖知识库默认查询模式与变体数，并写入运行/快照。 */
    @Test
    void startRunUsesKbQueryOptionsAndCommandOverride() {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb-1");
        kb.setName("Java 资料");
        kb.setTopK(5);
        kb.setSimilarityThreshold(0.5);
        kb.setQueryMode("multi_query");
        kb.setMultiQueryCount(4);
        when(knowledgeBaseMapper.selectById("kb-1")).thenReturn(kb);
        when(caseMapper.selectCount(any())).thenReturn(1L);
        when(runMapper.selectList(any())).thenReturn(List.of());
        AsyncJobVO job = new AsyncJobVO();
        job.setId("job-1");
        when(asyncJobService.submit(eq("rag_eval_run"), anyString(), anyString(), eq("{}")))
                .thenReturn(job);
        StartRagEvalRunCommand command = new StartRagEvalRunCommand();
        command.setKbId("kb-1");
        command.setQueryMode("off");
        command.setMultiQueryCount(2);

        RagEvalRunSummaryView view = service.startRun(command);

        assertEquals("off", view.getQueryMode());
        assertEquals(2, view.getMultiQueryCount());
        ArgumentCaptor<RagEvalRun> runCaptor = ArgumentCaptor.forClass(RagEvalRun.class);
        verify(runMapper).insert(runCaptor.capture());
        assertEquals("off", runCaptor.getValue().getQueryMode());
        assertEquals(2, runCaptor.getValue().getMultiQueryCount());
        assertEquals("off", runCaptor.getValue().getConfigSnapshot().get("queryMode"));
        assertEquals(2, runCaptor.getValue().getConfigSnapshot().get("multiQueryCount"));
    }

    /** 启动运行默认保存知识库混合配置，并写入运行实体与快照。 */
    @Test
    void startRunPersistsKbHybridDefaults() {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb-1");
        kb.setName("Java 资料");
        kb.setTopK(5);
        kb.setSimilarityThreshold(0.5);
        kb.setHybridEnabled(true);
        kb.setHybridFusion("rrf");
        kb.setHybridVectorWeight(0.7);
        kb.setHybridKeywordWeight(0.3);
        kb.setHybridRrfK(40);
        kb.setHybridVectorTopK(12);
        kb.setHybridKeywordTopK(8);
        kb.setHybridKeywordMinMatch(0.35);
        when(knowledgeBaseMapper.selectById("kb-1")).thenReturn(kb);
        when(caseMapper.selectCount(any())).thenReturn(1L);
        when(runMapper.selectList(any())).thenReturn(List.of());
        AsyncJobVO job = new AsyncJobVO();
        job.setId("job-1");
        when(asyncJobService.submit(eq("rag_eval_run"), anyString(), anyString(), eq("{}")))
                .thenReturn(job);
        StartRagEvalRunCommand command = new StartRagEvalRunCommand();
        command.setKbId("kb-1");

        RagEvalRunSummaryView view = service.startRun(command);

        assertTrue(view.getHybridEnabled());
        assertEquals("rrf", view.getHybridFusion());
        assertEquals(0.7, view.getHybridVectorWeight(), 1e-9);
        assertEquals(0.3, view.getHybridKeywordWeight(), 1e-9);
        assertEquals(40, view.getHybridRrfK());
        assertEquals(12, view.getHybridVectorTopK());
        assertEquals(8, view.getHybridKeywordTopK());
        assertEquals(0.35, view.getHybridKeywordMinMatch(), 1e-9);
        ArgumentCaptor<RagEvalRun> runCaptor = ArgumentCaptor.forClass(RagEvalRun.class);
        verify(runMapper).insert(runCaptor.capture());
        RagEvalRun run = runCaptor.getValue();
        assertTrue(run.getHybridEnabled());
        assertEquals("rrf", run.getHybridFusion());
        Map<String, Object> snapshot = run.getConfigSnapshot();
        assertEquals(true, snapshot.get("hybridEnabled"));
        assertEquals("rrf", snapshot.get("hybridFusion"));
        assertEquals(0.7, snapshot.get("hybridVectorWeight"));
        assertEquals(40, snapshot.get("hybridRrfK"));
        assertEquals(0.35, snapshot.get("hybridKeywordMinMatch"));
    }

    /** 启动运行保存精排配置与模型快照；未启用时不记录模型名。 */
    @Test
    void startRunPersistsRerankOptions() {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb-1");
        kb.setName("Java 资料");
        kb.setTopK(5);
        kb.setSimilarityThreshold(0.5);
        kb.setRerankEnabled(true);
        kb.setRerankCandidateTopK(25);
        kb.setRerankScoreThreshold(0.3);
        when(knowledgeBaseMapper.selectById("kb-1")).thenReturn(kb);
        when(caseMapper.selectCount(any())).thenReturn(1L);
        when(runMapper.selectList(any())).thenReturn(List.of());
        AsyncJobVO job = new AsyncJobVO();
        job.setId("job-1");
        when(asyncJobService.submit(eq("rag_eval_run"), anyString(), anyString(), eq("{}")))
                .thenReturn(job);
        StartRagEvalRunCommand command = new StartRagEvalRunCommand();
        command.setKbId("kb-1");

        RagEvalRunSummaryView view = service.startRun(command);

        assertTrue(view.getRerankEnabled());
        assertEquals(25, view.getRerankCandidateTopK());
        assertEquals(0.3, view.getRerankScoreThreshold(), 1e-9);
        assertEquals("qwen3-rerank", view.getRerankModel());
        assertEquals(0, view.getRerankFallbackCount());
        ArgumentCaptor<RagEvalRun> runCaptor = ArgumentCaptor.forClass(RagEvalRun.class);
        verify(runMapper).insert(runCaptor.capture());
        RagEvalRun run = runCaptor.getValue();
        assertTrue(run.getRerankEnabled());
        assertEquals(25, run.getRerankCandidateTopK());
        assertEquals("qwen3-rerank", run.getRerankModel());
        assertEquals(true, run.getConfigSnapshot().get("rerankEnabled"));
        assertEquals(25, run.getConfigSnapshot().get("rerankCandidateTopK"));
        assertEquals(0.3, run.getConfigSnapshot().get("rerankScoreThreshold"));
        assertEquals("qwen3-rerank", run.getConfigSnapshot().get("rerankModel"));

        StartRagEvalRunCommand disabled = new StartRagEvalRunCommand();
        disabled.setKbId("kb-1");
        disabled.setRerankEnabled(false);
        when(runMapper.selectList(any())).thenReturn(List.of());
        RagEvalRunSummaryView disabledView = service.startRun(disabled);
        assertFalse(disabledView.getRerankEnabled());
        assertNull(disabledView.getRerankModel());
    }

    /** 启动运行支持单次覆盖混合配置，非法参数不落库。 */
    @Test
    void startRunAppliesHybridOverrideAndRejectsInvalid() {
        when(caseMapper.selectCount(any())).thenReturn(1L);
        when(runMapper.selectList(any())).thenReturn(List.of());
        AsyncJobVO job = new AsyncJobVO();
        job.setId("job-1");
        when(asyncJobService.submit(eq("rag_eval_run"), anyString(), anyString(), eq("{}")))
                .thenReturn(job);
        StartRagEvalRunCommand command = new StartRagEvalRunCommand();
        command.setKbId("kb-1");
        command.setHybridEnabled(false);
        command.setHybridFusion("rrf");
        command.setHybridVectorWeight(0.8);
        command.setHybridKeywordWeight(0.2);
        command.setHybridRrfK(30);
        command.setHybridVectorTopK(9);
        command.setHybridKeywordTopK(7);
        command.setHybridKeywordMinMatch(0.25);

        RagEvalRunSummaryView view = service.startRun(command);

        assertFalse(view.getHybridEnabled());
        assertEquals("rrf", view.getHybridFusion());
        assertEquals(0.8, view.getHybridVectorWeight(), 1e-9);
        assertEquals(0.2, view.getHybridKeywordWeight(), 1e-9);
        assertEquals(30, view.getHybridRrfK());
        assertEquals(9, view.getHybridVectorTopK());
        assertEquals(7, view.getHybridKeywordTopK());
        assertEquals(0.25, view.getHybridKeywordMinMatch(), 1e-9);

        StartRagEvalRunCommand bad = new StartRagEvalRunCommand();
        bad.setKbId("kb-1");
        bad.setHybridFusion("linear");
        assertEquals("不支持的融合方式: linear",
                assertThrows(IllegalArgumentException.class, () -> service.startRun(bad)).getMessage());
    }

    /** 空评估集与进行中的任务不允许启动。 */
    @Test
    void startRunRejectsEmptyCasesOrActiveRun() {
        when(caseMapper.selectCount(any())).thenReturn(0L);
        StartRagEvalRunCommand command = new StartRagEvalRunCommand();
        command.setKbId("kb-1");
        assertEquals("评估集为空，请先添加评估用例",
                assertThrows(IllegalArgumentException.class, () -> service.startRun(command)).getMessage());

        when(caseMapper.selectCount(any())).thenReturn(1L);
        RagEvalRun live = run("run-live", "kb-1", "RUNNING", 5, 0.5);
        live.setJobId("job-live");
        AsyncJob liveJob = new AsyncJob();
        liveJob.setId("job-live");
        liveJob.setStatus(AsyncJob.STATUS_RUNNING);
        when(runMapper.selectList(any())).thenReturn(List.of(live));
        when(asyncJobMapper.selectById("job-live")).thenReturn(liveJob);
        assertEquals("该知识库已有评估任务进行中",
                assertThrows(IllegalArgumentException.class, () -> service.startRun(command)).getMessage());
        verify(runMapper, never()).insert(any(RagEvalRun.class));
    }

    /** 无 jobId 的残留运行在再次启动前被回收，不阻塞新运行。 */
    @Test
    void startRunRecoversDeadRunAndAllowsNew() {
        when(caseMapper.selectCount(any())).thenReturn(1L);
        RagEvalRun dead = run("run-dead", "kb-1", "PENDING", 5, 0.5);
        when(runMapper.selectList(any())).thenReturn(List.of(dead));
        AsyncJobVO job = new AsyncJobVO();
        job.setId("job-new");
        when(asyncJobService.submit(eq("rag_eval_run"), anyString(), anyString(), eq("{}")))
                .thenReturn(job);
        StartRagEvalRunCommand command = new StartRagEvalRunCommand();
        command.setKbId("kb-1");

        RagEvalRunSummaryView view = service.startRun(command);

        assertEquals("PENDING", view.getStatus());
        assertEquals(RagEvalRun.STATUS_FAILED, dead.getStatus());
        assertEquals("任务记录不存在或已结束", dead.getErrorMessage());
        verify(runMapper).updateById(dead);
        verify(runMapper).insert(any(RagEvalRun.class));
    }

    /** 数据库唯一索引冲突时映射为业务 400 文案。 */
    @Test
    void startRunMapsActiveIndexConflictToBadRequest() {
        when(caseMapper.selectCount(any())).thenReturn(1L);
        when(runMapper.selectList(any())).thenReturn(List.of());
        doThrow(new DuplicateKeyException("duplicate active run"))
                .when(runMapper).insert(any(RagEvalRun.class));
        StartRagEvalRunCommand command = new StartRagEvalRunCommand();
        command.setKbId("kb-1");

        assertEquals("该知识库已有评估任务进行中",
                assertThrows(IllegalArgumentException.class, () -> service.startRun(command)).getMessage());
        verify(asyncJobService, never()).submit(anyString(), anyString(), anyString(), anyString());
    }

    /** 执行运行：逐题检索计算指标、写结果快照并写回聚合指标。 */
    @Test
    void executeRunPersistsResultsAndAggregatesMetrics() {
        RagEvalRun run = run("run-1", "kb-1", "PENDING", 5, 0.5);
        when(runMapper.selectById("run-1")).thenReturn(run);
        RagEvalCase first = evalCase("case-1", "问题一", "chunk-a", "chunk-b");
        RagEvalCase second = evalCase("case-2", "问题二", "chunk-b");
        when(caseMapper.selectList(any())).thenReturn(List.of(first, second));
        when(knowledgeFacade.retrieve(any()))
                .thenReturn(retrievalResult(hit("chunk-x"), hit("chunk-a")))
                .thenReturn(retrievalResult(hit("chunk-b")));

        service.executeRun("run-1");

        assertEquals(RagEvalRun.STATUS_SUCCEEDED, run.getStatus());
        assertEquals(2, run.getCaseCount());
        assertEquals(0.75, run.getRecallAtK(), 1e-9);
        assertEquals(0.2, run.getPrecisionAtK(), 1e-9);
        assertEquals(0.75, run.getMrr(), 1e-9);
        assertEquals(0.6935, run.getNdcgAtK(), 1e-3);
        ArgumentCaptor<RagEvalCaseResult> captor = ArgumentCaptor.forClass(RagEvalCaseResult.class);
        verify(resultMapper, times(2)).insert(captor.capture());
        RagEvalCaseResult firstRow = captor.getAllValues().get(0);
        assertEquals(0, firstRow.getSequenceNo());
        assertEquals(2, firstRow.getHitCount());
        assertEquals(List.of("chunk-a"), firstRow.getMatchedChunkIds());
        assertEquals(List.of("chunk-b"), firstRow.getMissedChunkIds());
        assertEquals(0.5, firstRow.getRecallAtK(), 1e-9);
        assertEquals(0.5, firstRow.getReciprocalRank(), 1e-9);
    }

    /** 执行评估时将运行保存的查询模式/变体数传给结构化检索。 */
    @Test
    void executeRunPassesQueryOptionsToRetrieval() {
        RagEvalRun run = run("run-1", "kb-1", "PENDING", 5, 0.5);
        run.setQueryMode("multi_query");
        run.setMultiQueryCount(4);
        when(runMapper.selectById("run-1")).thenReturn(run);
        when(caseMapper.selectList(any())).thenReturn(List.of(evalCase("case-1", "问题一", "chunk-a")));
        when(knowledgeFacade.retrieve(any())).thenReturn(retrievalResult(hit("chunk-a")));

        service.executeRun("run-1");

        ArgumentCaptor<RetrievalRequest> captor = ArgumentCaptor.forClass(RetrievalRequest.class);
        verify(knowledgeFacade).retrieve(captor.capture());
        assertEquals("multi_query", captor.getValue().getQueryMode());
        assertEquals(4, captor.getValue().getMultiQueryCount());
    }

    /** 执行评估时将运行保存的混合配置透传给结构化检索。 */
    @Test
    void executeRunPassesHybridOptionsToRetrieval() {
        RagEvalRun run = run("run-1", "kb-1", "PENDING", 5, 0.5);
        run.setHybridEnabled(true);
        run.setHybridFusion("weighted_rrf");
        run.setHybridVectorWeight(0.7);
        run.setHybridKeywordWeight(0.3);
        run.setHybridRrfK(40);
        run.setHybridVectorTopK(12);
        run.setHybridKeywordTopK(8);
        run.setHybridKeywordMinMatch(0.35);
        when(runMapper.selectById("run-1")).thenReturn(run);
        when(caseMapper.selectList(any())).thenReturn(List.of(evalCase("case-1", "问题一", "chunk-a")));
        when(knowledgeFacade.retrieve(any())).thenReturn(retrievalResult(hit("chunk-a")));

        service.executeRun("run-1");

        ArgumentCaptor<RetrievalRequest> captor = ArgumentCaptor.forClass(RetrievalRequest.class);
        verify(knowledgeFacade).retrieve(captor.capture());
        RetrievalRequest request = captor.getValue();
        assertTrue(request.getHybridEnabled());
        assertEquals("weighted_rrf", request.getHybridFusion());
        assertEquals(0.7, request.getHybridVectorWeight(), 1e-9);
        assertEquals(0.3, request.getHybridKeywordWeight(), 1e-9);
        assertEquals(40, request.getHybridRrfK());
        assertEquals(12, request.getHybridVectorTopK());
        assertEquals(8, request.getHybridKeywordTopK());
        assertEquals(0.35, request.getHybridKeywordMinMatch(), 1e-9);
    }

    /** 执行评估时透传精排配置，并记录单题与运行级精排回退。 */
    @Test
    void executeRunPassesRerankOptionsAndRecordsFallback() {
        RagEvalRun run = run("run-1", "kb-1", "PENDING", 5, 0.5);
        run.setRerankEnabled(true);
        run.setRerankCandidateTopK(25);
        run.setRerankScoreThreshold(0.3);
        when(runMapper.selectById("run-1")).thenReturn(run);
        when(caseMapper.selectList(any())).thenReturn(List.of(evalCase("case-1", "问题一", "chunk-a")));
        RetrievalResult retrieval = retrievalResult(hit("chunk-a"));
        retrieval.setRerankFallback(true);
        when(knowledgeFacade.retrieve(any())).thenReturn(retrieval);

        service.executeRun("run-1");

        ArgumentCaptor<RetrievalRequest> requestCaptor = ArgumentCaptor.forClass(RetrievalRequest.class);
        verify(knowledgeFacade).retrieve(requestCaptor.capture());
        assertTrue(requestCaptor.getValue().getRerankEnabled());
        assertEquals(25, requestCaptor.getValue().getRerankCandidateTopK());
        assertEquals(0.3, requestCaptor.getValue().getRerankScoreThreshold(), 1e-9);
        ArgumentCaptor<RagEvalCaseResult> rowCaptor = ArgumentCaptor.forClass(RagEvalCaseResult.class);
        verify(resultMapper).insert(rowCaptor.capture());
        assertTrue(Boolean.TRUE.equals(rowCaptor.getValue().getRerankFallback()));
        assertEquals(1, run.getRerankFallbackCount());
        when(resultMapper.selectList(any())).thenReturn(List.of(rowCaptor.getValue()));
        RagEvalRunDetailView detail = service.getRun("run-1");
        assertEquals(1, detail.getRun().getRerankFallbackCount());
        assertTrue(detail.getResults().get(0).isRerankFallback());
    }

    /** 执行评估时记录单题回退/实际查询，并聚合运行级回退题数。 */
    @Test
    void executeRunRecordsRewriteFallbackAndEffectiveQueries() {
        RagEvalRun run = run("run-1", "kb-1", "PENDING", 5, 0.5);
        run.setQueryMode("multi_query");
        run.setMultiQueryCount(4);
        when(runMapper.selectById("run-1")).thenReturn(run);
        when(caseMapper.selectList(any())).thenReturn(List.of(evalCase("case-1", "问题一", "chunk-a")));
        RetrievalResult retrieval = retrievalResult(hit("chunk-a"));
        retrieval.setRewriteFallback(true);
        retrieval.setKeywordFallback(true);
        retrieval.setEffectiveQueries(List.of("问题一"));
        when(knowledgeFacade.retrieve(any())).thenReturn(retrieval);

        service.executeRun("run-1");

        ArgumentCaptor<RagEvalCaseResult> rowCaptor = ArgumentCaptor.forClass(RagEvalCaseResult.class);
        verify(resultMapper).insert(rowCaptor.capture());
        RagEvalCaseResult row = rowCaptor.getValue();
        assertTrue(Boolean.TRUE.equals(row.getRewriteFallback()));
        assertTrue(Boolean.TRUE.equals(row.getKeywordFallback()));
        assertEquals(List.of("问题一"), row.getEffectiveQueries());
        assertEquals(1, run.getQueryFallbackCount());
        assertEquals(1, run.getKeywordFallbackCount());

        when(resultMapper.selectList(any())).thenReturn(List.of(row));
        RagEvalRunDetailView detail = service.getRun("run-1");
        assertEquals(1, detail.getRun().getQueryFallbackCount());
        assertEquals(1, detail.getRun().getKeywordFallbackCount());
        assertEquals(1, detail.getResults().size());
        assertTrue(detail.getResults().get(0).isRewriteFallback());
        assertTrue(detail.getResults().get(0).isKeywordFallback());
        assertEquals(List.of("问题一"), detail.getResults().get(0).getEffectiveQueries());
    }

    /** 检索异常时运行标 FAILED 并写入错误，抛出异常给异步调度器。 */
    @Test
    void executeRunMarksFailedWhenRetrievalFails() {
        RagEvalRun run = run("run-2", "kb-1", "PENDING", 5, 0.5);
        when(runMapper.selectById("run-2")).thenReturn(run);
        when(caseMapper.selectList(any())).thenReturn(List.of(evalCase("case-1", "问题", "chunk-a")));
        when(knowledgeFacade.retrieve(any())).thenThrow(new RuntimeException("vector down"));

        assertThrows(IllegalStateException.class, () -> service.executeRun("run-2"));
        assertEquals(RagEvalRun.STATUS_FAILED, run.getStatus());
        assertTrue(run.getErrorMessage().contains("vector down"));
    }

    /** 对比：同库两次成功运行返回差值；跨库/未完成拒绝。 */
    @Test
    void compareRunsValidatesAndComputesDelta() {
        RagEvalRun base = run("base", "kb-1", "SUCCEEDED", 5, 0.5);
        base.setRecallAtK(0.5);
        base.setPrecisionAtK(0.2);
        base.setMrr(0.4);
        base.setNdcgAtK(0.3);
        RagEvalRun target = run("target", "kb-1", "SUCCEEDED", 5, 0.5);
        target.setRecallAtK(0.75);
        target.setPrecisionAtK(0.3);
        target.setMrr(0.6);
        target.setNdcgAtK(0.5);
        when(runMapper.selectById("base")).thenReturn(base);
        when(runMapper.selectById("target")).thenReturn(target);

        RagEvalRunCompareView view = service.compareRuns("base", "target");
        assertEquals(0.25, view.getRecallAtK().getDelta(), 1e-9);
        assertEquals(0.1, view.getPrecisionAtK().getDelta(), 1e-9);
        assertEquals(0.2, view.getMrr().getDelta(), 1e-9);
        assertEquals(0.2, view.getNdcgAtK().getDelta(), 1e-9);

        RagEvalRun otherKb = run("other", "kb-2", "SUCCEEDED", 5, 0.5);
        when(runMapper.selectById("other")).thenReturn(otherKb);
        assertEquals("只能对同一知识库的运行进行对比",
                assertThrows(IllegalArgumentException.class,
                        () -> service.compareRuns("base", "other")).getMessage());

        RagEvalRun pending = run("pending", "kb-1", "RUNNING", 5, 0.5);
        when(runMapper.selectById("pending")).thenReturn(pending);
        assertEquals("只能对比已完成的评估运行",
                assertThrows(IllegalArgumentException.class,
                        () -> service.compareRuns("base", "pending")).getMessage());
    }

    /** 过期回收：任务失败后仍 PENDING/RUNNING 的运行置 FAILED。 */
    @Test
    void failStaleRunsForFailedJobs() {
        AsyncJob job = new AsyncJob();
        job.setJobType("rag_eval_run");
        job.setStatus(AsyncJob.STATUS_FAILED);
        job.setRefId("run-stale");
        when(asyncJobMapper.selectList(any())).thenReturn(List.of(job));
        RagEvalRun run = run("run-stale", "kb-1", "RUNNING", 5, 0.5);
        when(runMapper.selectById("run-stale")).thenReturn(run);

        int updated = service.failStaleRunsForFailedJobs();

        assertEquals(1, updated);
        assertEquals(RagEvalRun.STATUS_FAILED, run.getStatus());
        assertEquals("任务超时或进程中断", run.getErrorMessage());
        verify(runMapper).updateById(run);
    }

    /** 启动回收：所有残留 PENDING/RUNNING 运行（含无任务行的）均置 FAILED。 */
    @Test
    void failInterruptedRunsOnStartup() {
        RagEvalRun pending = run("run-pending", "kb-1", "PENDING", 5, 0.5);
        RagEvalRun running = run("run-running", "kb-2", "RUNNING", 5, 0.5);
        running.setJobId("job-running");
        when(runMapper.selectList(any())).thenReturn(List.of(pending, running));

        int updated = service.failInterruptedRunsOnStartup();

        assertEquals(2, updated);
        assertEquals(RagEvalRun.STATUS_FAILED, pending.getStatus());
        assertEquals(RagEvalRun.STATUS_FAILED, running.getStatus());
        verify(runMapper, times(2)).updateById(any(RagEvalRun.class));
    }

    private static DocumentChunk chunk(String id, String docId, String kbId, int position) {
        DocumentChunk chunk = new DocumentChunk();
        chunk.setId(id);
        chunk.setDocumentId(docId);
        chunk.setKbId(kbId);
        chunk.setPosition(position);
        return chunk;
    }

    private static RagEvalCaseImportItem item(String query, String chunkId) {
        RagEvalCaseImportItem item = new RagEvalCaseImportItem();
        item.setQuery(query);
        RagEvalExpectedChunk ref = new RagEvalExpectedChunk();
        ref.setChunkId(chunkId);
        item.setExpectedChunks(List.of(ref));
        return item;
    }

    private static RagEvalRun run(String id, String kbId, String status, int topK, double threshold) {
        RagEvalRun run = new RagEvalRun();
        run.setId(id);
        run.setKbId(kbId);
        run.setStatus(status);
        run.setTopK(topK);
        run.setSimilarityThreshold(threshold);
        run.setStrategyId("vector");
        run.setMetricVersion("rag-eval-v1");
        run.setCaseCount(0);
        return run;
    }

    private static RagEvalCase evalCase(String id, String query, String... chunkIds) {
        RagEvalCase item = new RagEvalCase();
        item.setId(id);
        item.setKbId("kb-1");
        item.setQuery(query);
        List<Object> rows = new ArrayList<>();
        for (String chunkId : chunkIds) {
            Map<String, Object> map = new HashMap<>();
            map.put("chunkId", chunkId);
            rows.add(map);
        }
        item.setExpectedChunks(rows);
        return item;
    }

    private static RetrievalHit hit(String chunkId) {
        RetrievalHit hit = new RetrievalHit();
        hit.setChunkId(chunkId);
        return hit;
    }

    private static RetrievalResult retrievalResult(RetrievalHit... hits) {
        RetrievalResult result = new RetrievalResult();
        result.setHits(new ArrayList<>(List.of(hits)));
        return result;
    }
}
