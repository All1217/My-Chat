package com.mychat.service.knowledge.eval;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.config.RerankProperties;
import com.mychat.entity.po.AsyncJob;
import com.mychat.entity.po.DocumentChunk;
import com.mychat.entity.po.DocumentMeta;
import com.mychat.entity.po.KnowledgeBase;
import com.mychat.entity.po.KnowledgeBaseSettings;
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
import com.mychat.service.knowledge.KnowledgeRetrievalService;
import com.mychat.service.knowledge.api.KbScope;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.service.knowledge.api.KnowledgeJobs;
import com.mychat.service.knowledge.api.QueryRewriteMode;
import com.mychat.service.knowledge.api.RagEvalCaseExportView;
import com.mychat.service.knowledge.api.RagEvalCaseImportCommand;
import com.mychat.service.knowledge.api.RagEvalCaseImportItem;
import com.mychat.service.knowledge.api.RagEvalCaseResultView;
import com.mychat.service.knowledge.api.RagEvalCaseView;
import com.mychat.service.knowledge.api.RagEvalExpectedChunk;
import com.mychat.service.knowledge.api.RagEvalImportResultView;
import com.mychat.service.knowledge.api.RagEvalMetricDelta;
import com.mychat.service.knowledge.api.RagEvalRunCompareView;
import com.mychat.service.knowledge.api.RagEvalRunDetailView;
import com.mychat.service.knowledge.api.RagEvalRunSummaryView;
import com.mychat.service.knowledge.api.RagEvaluationFacade;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.api.SaveRagEvalCaseCommand;
import com.mychat.service.knowledge.api.StartRagEvalRunCommand;
import com.mychat.vo.AsyncJobVO;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * RAG 检索评估服务：用例 CRUD/导入导出、异步运行、历史详情、对比与过期回收。
 */
@Slf4j
@Service
public class RagEvaluationService implements RagEvaluationFacade {

    private static final int ERROR_MAX_CHARS = 1000;

    private final RagEvalCaseMapper caseMapper;
    private final RagEvalRunMapper runMapper;
    private final RagEvalCaseResultMapper resultMapper;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final DocumentChunkMapper documentChunkMapper;
    private final DocumentMetaMapper documentMetaMapper;
    private final KnowledgeFacade knowledgeFacade;
    private final AsyncJobMapper asyncJobMapper;
    private final AsyncJobService asyncJobService;
    private final ObjectMapper objectMapper;
    private final RerankProperties rerankProperties;

    /** 注入评估持久层、知识库检索门面与异步任务服务（@Lazy 打破 JobHandler 构造循环）。 */
    public RagEvaluationService(
            RagEvalCaseMapper caseMapper,
            RagEvalRunMapper runMapper,
            RagEvalCaseResultMapper resultMapper,
            KnowledgeBaseMapper knowledgeBaseMapper,
            DocumentChunkMapper documentChunkMapper,
            DocumentMetaMapper documentMetaMapper,
            KnowledgeFacade knowledgeFacade,
            AsyncJobMapper asyncJobMapper,
            @Lazy AsyncJobService asyncJobService,
            ObjectMapper objectMapper,
            RerankProperties rerankProperties) {
        this.caseMapper = caseMapper;
        this.runMapper = runMapper;
        this.resultMapper = resultMapper;
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.documentChunkMapper = documentChunkMapper;
        this.documentMetaMapper = documentMetaMapper;
        this.knowledgeFacade = knowledgeFacade;
        this.asyncJobMapper = asyncJobMapper;
        this.asyncJobService = asyncJobService;
        this.objectMapper = objectMapper;
        this.rerankProperties = rerankProperties;
    }

    /** 按知识库列出评估用例，创建时间升序。 */
    @Override
    public List<RagEvalCaseView> listCases(String kbId) {
        requireKb(kbId);
        LambdaQueryWrapper<RagEvalCase> query = new LambdaQueryWrapper<>();
        query.eq(RagEvalCase::getKbId, kbId.trim())
                .orderByAsc(RagEvalCase::getCreatedAt)
                .orderByAsc(RagEvalCase::getId);
        List<RagEvalCase> rows = caseMapper.selectList(query);
        List<RagEvalCaseView> out = new ArrayList<>();
        if (rows != null) {
            for (RagEvalCase row : rows) {
                out.add(toCaseView(row));
            }
        }
        return out;
    }

    /** 新增评估用例：校验问题与期望 chunk 后保存快照。 */
    @Override
    public RagEvalCaseView createCase(SaveRagEvalCaseCommand command) {
        if (command == null) {
            throw new IllegalArgumentException("评估用例不能为空");
        }
        KnowledgeBase kb = requireKb(command.getKbId());
        String query = validateQuery(command.getQuery());
        List<RagEvalExpectedChunk> expected = normalizeExpectedChunks(kb.getId(), command.getExpectedChunks());
        RagEvalCase row = new RagEvalCase();
        LocalDateTime now = LocalDateTime.now();
        row.setId(UUID.randomUUID().toString());
        row.setKbId(kb.getId());
        row.setQuery(query);
        row.setGroundTruthAnswer(command.getGroundTruthAnswer());
        row.setExpectedChunks(toObjectList(expected));
        row.setCreatedAt(now);
        row.setUpdatedAt(now);
        caseMapper.insert(row);
        return toCaseView(row);
    }

    /** 编辑评估用例：不改变所属知识库，重新校验并覆盖期望 chunk 快照。 */
    @Override
    public RagEvalCaseView updateCase(String id, SaveRagEvalCaseCommand command) {
        if (!StringUtils.hasText(id)) {
            throw new IllegalArgumentException("评估用例不存在");
        }
        RagEvalCase existing = caseMapper.selectById(id.trim());
        if (existing == null) {
            throw new IllegalArgumentException("评估用例不存在");
        }
        if (command == null) {
            throw new IllegalArgumentException("评估用例不能为空");
        }
        if (StringUtils.hasText(command.getKbId()) && !existing.getKbId().equals(command.getKbId().trim())) {
            throw new IllegalArgumentException("不能修改评估用例所属知识库");
        }
        String query = validateQuery(command.getQuery());
        List<RagEvalExpectedChunk> expected = normalizeExpectedChunks(existing.getKbId(), command.getExpectedChunks());
        existing.setQuery(query);
        existing.setGroundTruthAnswer(command.getGroundTruthAnswer());
        existing.setExpectedChunks(toObjectList(expected));
        existing.setUpdatedAt(LocalDateTime.now());
        caseMapper.updateById(existing);
        return toCaseView(existing);
    }

    /** 删除评估用例；历史运行结果已保存快照，不受影响。 */
    @Override
    public void deleteCase(String id) {
        if (!StringUtils.hasText(id) || caseMapper.selectById(id.trim()) == null) {
            throw new IllegalArgumentException("评估用例不存在");
        }
        caseMapper.deleteById(id.trim());
    }

    /** 导出某知识库全部评估用例，导出结构与导入结构同源。 */
    @Override
    public RagEvalCaseExportView exportCases(String kbId) {
        KnowledgeBase kb = requireKb(kbId);
        List<RagEvalCaseView> cases = listCases(kb.getId());
        RagEvalCaseExportView out = new RagEvalCaseExportView();
        out.setKbId(kb.getId());
        out.setKbName(kb.getName());
        out.setMetricVersion(RagRetrievalMetrics.VERSION);
        out.setExportedAt(LocalDateTime.now());
        for (RagEvalCaseView item : cases) {
            RagEvalCaseImportItem export = new RagEvalCaseImportItem();
            export.setQuery(item.getQuery());
            export.setGroundTruthAnswer(item.getGroundTruthAnswer());
            export.setExpectedChunks(item.getExpectedChunks());
            out.getCases().add(export);
        }
        return out;
    }

    /** 导入评估用例：先全量校验，任一条非法整体失败；通过后批量落库。 */
    @Override
    @Transactional(rollbackFor = Exception.class)
    public RagEvalImportResultView importCases(RagEvalCaseImportCommand command) {
        if (command == null || !StringUtils.hasText(command.getKbId())) {
            throw new IllegalArgumentException("必须绑定知识库");
        }
        KnowledgeBase kb = requireKb(command.getKbId());
        List<RagEvalCaseImportItem> items = command.getCases();
        if (items == null || items.isEmpty()) {
            throw new IllegalArgumentException("评估用例不能为空");
        }
        // 1. 全量校验并构造实体，避免部分写入
        List<RagEvalCase> rows = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();
        for (RagEvalCaseImportItem item : items) {
            if (item == null) {
                throw new IllegalArgumentException("评估用例不能为空");
            }
            RagEvalCase row = new RagEvalCase();
            row.setId(UUID.randomUUID().toString());
            row.setKbId(kb.getId());
            row.setQuery(validateQuery(item.getQuery()));
            row.setGroundTruthAnswer(item.getGroundTruthAnswer());
            row.setExpectedChunks(toObjectList(normalizeExpectedChunks(kb.getId(), item.getExpectedChunks())));
            row.setCreatedAt(now);
            row.setUpdatedAt(now);
            rows.add(row);
        }
        // 2. 批量写入
        for (RagEvalCase row : rows) {
            caseMapper.insert(row);
        }
        RagEvalImportResultView result = new RagEvalImportResultView();
        result.setKbId(kb.getId());
        result.setImported(rows.size());
        return result;
    }

    /** 提交异步评估：校验参数与运行状态，落 PENDING 后提交 rag_eval_run 任务。 */
    @Override
    public RagEvalRunSummaryView startRun(StartRagEvalRunCommand command) {
        if (command == null || !StringUtils.hasText(command.getKbId())) {
            throw new IllegalArgumentException("必须绑定知识库");
        }
        KnowledgeBase kb = requireKb(command.getKbId());
        Long caseCount = caseMapper.selectCount(
                new LambdaQueryWrapper<RagEvalCase>().eq(RagEvalCase::getKbId, kb.getId()));
        int count = caseCount == null ? 0 : caseCount.intValue();
        if (count == 0) {
            throw new IllegalArgumentException("评估集为空，请先添加评估用例");
        }
        int topK = command.getTopK() != null
                ? command.getTopK() : KnowledgeBaseSettings.topKOrDefault(kb.getTopK());
        double threshold = command.getSimilarityThreshold() != null
                ? command.getSimilarityThreshold()
                : KnowledgeBaseSettings.thresholdOrDefault(kb.getSimilarityThreshold());
        KnowledgeBaseSettings.validate(
                KnowledgeBaseSettings.DEFAULT_CHUNK_SIZE,
                KnowledgeBaseSettings.DEFAULT_CHUNK_OVERLAP,
                topK,
                threshold);
        QueryRewriteMode queryMode = resolveQueryMode(command.getQueryMode(), kb);
        int queryCount = resolveQueryCount(command.getMultiQueryCount(), kb);
        KnowledgeBaseSettings.validateQueryOptions(queryMode.wireValue(), queryCount);
        ResolvedHybrid hybrid = resolveHybridOptions(
                command.getHybridEnabled(), command.getHybridFusion(), command.getHybridVectorWeight(),
                command.getHybridKeywordWeight(), command.getHybridRrfK(), command.getHybridVectorTopK(),
                command.getHybridKeywordTopK(), command.getHybridKeywordMinMatch(), kb);
        ResolvedRerank rerank = resolveRerankOptions(
                command.getRerankEnabled(), command.getRerankCandidateTopK(),
                command.getRerankScoreThreshold(), kb);
        List<RagEvalRun> activeRuns = runMapper.selectList(new LambdaQueryWrapper<RagEvalRun>()
                .eq(RagEvalRun::getKbId, kb.getId())
                .in(RagEvalRun::getStatus, RagEvalRun.STATUS_PENDING, RagEvalRun.STATUS_RUNNING));
        if (activeRuns != null) {
            for (RagEvalRun activeRun : activeRuns) {
                if (isDeadRun(activeRun)) {
                    markFailed(activeRun, "任务记录不存在或已结束");
                } else {
                    throw new IllegalArgumentException("该知识库已有评估任务进行中");
                }
            }
        }
        RagEvalRun run = new RagEvalRun();
        LocalDateTime now = LocalDateTime.now();
        run.setId(UUID.randomUUID().toString());
        run.setKbId(kb.getId());
        run.setStatus(RagEvalRun.STATUS_PENDING);
        run.setStrategyId(RetrievalRequest.DEFAULT_STRATEGY);
        run.setTopK(topK);
        run.setSimilarityThreshold(threshold);
        run.setMetricVersion(RagRetrievalMetrics.VERSION);
        run.setQueryMode(queryMode.wireValue());
        run.setMultiQueryCount(queryCount);
        run.setQueryFallbackCount(0);
        run.setKeywordFallbackCount(0);
        run.setRerankFallbackCount(0);
        applyHybridRun(run, hybrid);
        applyRerankRun(run, rerank);
        run.setConfigSnapshot(configSnapshot(kb, topK, threshold, count, queryMode, queryCount,
                hybrid, rerank));
        run.setCaseCount(count);
        run.setCreatedAt(now);
        run.setUpdatedAt(now);
        try {
            runMapper.insert(run);
        } catch (DuplicateKeyException exception) {
            throw new IllegalArgumentException("该知识库已有评估任务进行中");
        }
        submitRunJob(kb, run);
        return toSummaryView(run);
    }

    /** 列出某知识库评估运行历史，按创建时间倒序。 */
    @Override
    public List<RagEvalRunSummaryView> listRuns(String kbId) {
        requireKb(kbId);
        LambdaQueryWrapper<RagEvalRun> query = new LambdaQueryWrapper<>();
        query.eq(RagEvalRun::getKbId, kbId.trim())
                .orderByDesc(RagEvalRun::getCreatedAt)
                .orderByDesc(RagEvalRun::getId);
        List<RagEvalRun> rows = runMapper.selectList(query);
        List<RagEvalRunSummaryView> out = new ArrayList<>();
        if (rows != null) {
            for (RagEvalRun row : rows) {
                out.add(toSummaryView(row));
            }
        }
        return out;
    }

    /** 查看运行详情：摘要 + 配置快照 + 按顺序排列的单题结果。 */
    @Override
    public RagEvalRunDetailView getRun(String runId) {
        RagEvalRun run = requireRun(runId);
        LambdaQueryWrapper<RagEvalCaseResult> query = new LambdaQueryWrapper<>();
        query.eq(RagEvalCaseResult::getRunId, run.getId())
                .orderByAsc(RagEvalCaseResult::getSequenceNo)
                .orderByAsc(RagEvalCaseResult::getId);
        List<RagEvalCaseResult> rows = resultMapper.selectList(query);
        RagEvalRunDetailView detail = new RagEvalRunDetailView();
        detail.setRun(toSummaryView(run));
        detail.setConfigSnapshot(run.getConfigSnapshot() == null
                ? new LinkedHashMap<>() : new LinkedHashMap<>(run.getConfigSnapshot()));
        if (rows != null) {
            for (RagEvalCaseResult row : rows) {
                detail.getResults().add(toResultView(row));
            }
        }
        return detail;
    }

    /** 对比同知识库两次已完成运行的指标差值（target - base）。 */
    @Override
    public RagEvalRunCompareView compareRuns(String baseRunId, String targetRunId) {
        RagEvalRun base = requireRun(baseRunId);
        RagEvalRun target = requireRun(targetRunId);
        if (!base.getKbId().equals(target.getKbId())) {
            throw new IllegalArgumentException("只能对同一知识库的运行进行对比");
        }
        if (!RagEvalRun.STATUS_SUCCEEDED.equals(base.getStatus())
                || !RagEvalRun.STATUS_SUCCEEDED.equals(target.getStatus())) {
            throw new IllegalArgumentException("只能对比已完成的评估运行");
        }
        RagEvalRunCompareView view = new RagEvalRunCompareView();
        view.setBase(toSummaryView(base));
        view.setTarget(toSummaryView(target));
        view.setRecallAtK(delta(base.getRecallAtK(), target.getRecallAtK()));
        view.setPrecisionAtK(delta(base.getPrecisionAtK(), target.getPrecisionAtK()));
        view.setMrr(delta(base.getMrr(), target.getMrr()));
        view.setNdcgAtK(delta(base.getNdcgAtK(), target.getNdcgAtK()));
        return view;
    }

    /** 启动回收：把任务已失败的 PENDING/RUNNING 评估运行标为 FAILED。 */
    @Override
    public int failStaleRunsForFailedJobs() {
        LambdaQueryWrapper<AsyncJob> query = new LambdaQueryWrapper<>();
        query.eq(AsyncJob::getJobType, KnowledgeJobs.RAG_EVAL_RUN)
                .eq(AsyncJob::getStatus, AsyncJob.STATUS_FAILED);
        List<AsyncJob> jobs = asyncJobMapper.selectList(query);
        if (jobs == null || jobs.isEmpty()) {
            return 0;
        }
        Set<String> refIds = new LinkedHashSet<>();
        for (AsyncJob job : jobs) {
            if (StringUtils.hasText(job.getRefId())) {
                refIds.add(job.getRefId().trim());
            }
        }
        int updated = 0;
        for (String runId : refIds) {
            RagEvalRun run = runMapper.selectById(runId);
            if (run == null || !(RagEvalRun.STATUS_PENDING.equals(run.getStatus())
                    || RagEvalRun.STATUS_RUNNING.equals(run.getStatus()))) {
                continue;
            }
            if (markFailed(run, "任务超时或进程中断")) {
                updated++;
            }
        }
        if (updated > 0) {
            log.warn("已将 {} 条卡住的 RAG 评估运行标为 FAILED", updated);
        }
        return updated;
    }

    /** 启动回收：进程已重启，所有残留 PENDING/RUNNING 运行都失去执行线程，统一标失败。 */
    @Override
    public int failInterruptedRunsOnStartup() {
        List<RagEvalRun> activeRuns = runMapper.selectList(new LambdaQueryWrapper<RagEvalRun>()
                .in(RagEvalRun::getStatus, RagEvalRun.STATUS_PENDING, RagEvalRun.STATUS_RUNNING));
        if (activeRuns == null || activeRuns.isEmpty()) {
            return 0;
        }
        int updated = 0;
        for (RagEvalRun run : activeRuns) {
            if (markFailed(run, "任务中断或进程重启")) {
                updated++;
            }
        }
        if (updated > 0) {
            log.warn("启动回收已将 {} 条未完成的 RAG 评估运行标为 FAILED", updated);
        }
        return updated;
    }

    /**
     * 异步任务线程执行评估：逐题调用结构化检索引擎、计算指标、落单题快照，最后写汇总并置终态。
     */
    public void executeRun(String runId) {
        RagEvalRun run = runMapper.selectById(runId);
        if (run == null) {
            throw new IllegalArgumentException("评估运行不存在");
        }
        if (RagEvalRun.STATUS_SUCCEEDED.equals(run.getStatus())
                || RagEvalRun.STATUS_FAILED.equals(run.getStatus())) {
            return;
        }
        LocalDateTime started = LocalDateTime.now();
        run.setStatus(RagEvalRun.STATUS_RUNNING);
        run.setStartedAt(started);
        run.setUpdatedAt(started);
        runMapper.updateById(run);
        try {
            // 1. 按创建顺序加载当前知识库全部用例
            List<RagEvalCase> cases = caseMapper.selectList(new LambdaQueryWrapper<RagEvalCase>()
                    .eq(RagEvalCase::getKbId, run.getKbId())
                    .orderByAsc(RagEvalCase::getCreatedAt)
                    .orderByAsc(RagEvalCase::getId));
            if (cases == null || cases.isEmpty()) {
                throw new IllegalStateException("评估集为空，请先添加评估用例");
            }
            // 2. 逐题检索、计算指标并落单题快照
            List<RagEvalCaseResult> results = new ArrayList<>(cases.size());
            for (int i = 0; i < cases.size(); i++) {
                results.add(evaluateOne(run, cases.get(i), i));
            }
            // 3. 汇总平均指标并写运行终态
            RagRetrievalMetrics.CaseMetrics avg = RagRetrievalMetrics.average(results.stream()
                    .map(r -> new RagRetrievalMetrics.CaseMetrics(
                            value(r.getRecallAtK()), value(r.getPrecisionAtK()),
                            value(r.getReciprocalRank()), value(r.getNdcgAtK())))
                    .toList());
            LocalDateTime finished = LocalDateTime.now();
            int fallbackCount = (int) results.stream()
                    .filter(row -> Boolean.TRUE.equals(row.getRewriteFallback()))
                    .count();
            int keywordFallbackCount = (int) results.stream()
                    .filter(row -> Boolean.TRUE.equals(row.getKeywordFallback()))
                    .count();
            int rerankFallbackCount = (int) results.stream()
                    .filter(row -> Boolean.TRUE.equals(row.getRerankFallback()))
                    .count();
            run.setStatus(RagEvalRun.STATUS_SUCCEEDED);
            run.setCaseCount(cases.size());
            run.setQueryFallbackCount(fallbackCount);
            run.setKeywordFallbackCount(keywordFallbackCount);
            run.setRerankFallbackCount(rerankFallbackCount);
            run.setRecallAtK(avg.recallAtK());
            run.setPrecisionAtK(avg.precisionAtK());
            run.setMrr(avg.mrr());
            run.setNdcgAtK(avg.ndcgAtK());
            run.setFinishedAt(finished);
            run.setUpdatedAt(finished);
            runMapper.updateById(run);
        } catch (Exception exception) {
            // 失败时写 FAILED 与错误信息，再抛给异步调度器标记任务失败
            markFailed(run, exception.getMessage());
            log.warn("RAG 评估失败 runId={}: {}", runId, exception.getMessage());
            throw new IllegalStateException("评估失败：" + (exception.getMessage() == null
                    ? "未知错误" : exception.getMessage()), exception);
        }
    }

    /** 执行单题评估：调用检索门面、计算指标并写入快照。 */
    private RagEvalCaseResult evaluateOne(RagEvalRun run, RagEvalCase item, int sequenceNo) {
        RetrievalRequest request = new RetrievalRequest();
        request.setKbId(run.getKbId());
        request.setQuery(item.getQuery());
        request.setTopK(run.getTopK());
        request.setSimilarityThreshold(run.getSimilarityThreshold());
        request.setScope(KbScope.VECTOR);
        request.setStrategyId(RetrievalRequest.DEFAULT_STRATEGY);
        request.setQueryMode(run.getQueryMode() == null ? QueryRewriteMode.OFF.wireValue() : run.getQueryMode());
        request.setMultiQueryCount(run.getMultiQueryCount() == null
                ? KnowledgeBaseSettings.DEFAULT_MULTI_QUERY_COUNT : run.getMultiQueryCount());
        request.setHybridEnabled(Boolean.TRUE.equals(run.getHybridEnabled()));
        request.setHybridFusion(KnowledgeBaseSettings.normalizeHybridFusion(run.getHybridFusion()));
        request.setHybridVectorWeight(KnowledgeBaseSettings.hybridVectorWeightOrDefault(
                run.getHybridVectorWeight()));
        request.setHybridKeywordWeight(KnowledgeBaseSettings.hybridKeywordWeightOrDefault(
                run.getHybridKeywordWeight()));
        request.setHybridRrfK(KnowledgeBaseSettings.hybridRrfKOrDefault(run.getHybridRrfK()));
        request.setHybridVectorTopK(KnowledgeBaseSettings.hybridVectorTopKOrDefault(
                run.getHybridVectorTopK()));
        request.setHybridKeywordTopK(KnowledgeBaseSettings.hybridKeywordTopKOrDefault(
                run.getHybridKeywordTopK()));
        request.setHybridKeywordMinMatch(KnowledgeBaseSettings.hybridKeywordMinMatchOrDefault(
                run.getHybridKeywordMinMatch()));
        request.setRerankEnabled(Boolean.TRUE.equals(run.getRerankEnabled()));
        request.setRerankCandidateTopK(KnowledgeBaseSettings.rerankCandidateTopKOrDefault(
                run.getRerankCandidateTopK()));
        request.setRerankScoreThreshold(KnowledgeBaseSettings.rerankScoreThresholdOrDefault(
                run.getRerankScoreThreshold()));
        RetrievalResult retrieval = knowledgeFacade.retrieve(request);
        List<RetrievalHit> hits = retrieval == null || retrieval.getHits() == null
                ? List.of() : retrieval.getHits();
        boolean rewriteFallback = retrieval != null && retrieval.isRewriteFallback();
        boolean keywordFallback = retrieval != null && retrieval.isKeywordFallback();
        boolean rerankFallback = retrieval != null && retrieval.isRerankFallback();
        List<String> effectiveQueries = retrieval != null
                && retrieval.getEffectiveQueries() != null
                && !retrieval.getEffectiveQueries().isEmpty()
                ? retrieval.getEffectiveQueries()
                : List.of(item.getQuery());
        List<RagEvalExpectedChunk> expected = parseExpected(item.getExpectedChunks());
        List<String> expectedIds = expected.stream()
                .map(RagEvalExpectedChunk::getChunkId)
                .filter(Objects::nonNull)
                .toList();
        RagRetrievalMetrics.CaseMetrics metrics = RagRetrievalMetrics.evaluate(expectedIds, hits, run.getTopK());
        Set<String> hitIds = hits.stream()
                .limit(run.getTopK())
                .map(RetrievalHit::getChunkId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<String> matched = expectedIds.stream().filter(hitIds::contains).toList();
        List<String> missed = expectedIds.stream().filter(id -> !hitIds.contains(id)).toList();
        RagEvalCaseResult row = new RagEvalCaseResult();
        row.setId(UUID.randomUUID().toString());
        row.setRunId(run.getId());
        row.setCaseId(item.getId());
        row.setSequenceNo(sequenceNo);
        row.setQuery(item.getQuery());
        row.setGroundTruthAnswer(item.getGroundTruthAnswer());
        row.setExpectedChunks(toObjectList(expected));
        row.setHits(toObjectList(hits));
        row.setHitCount(hits.size());
        row.setMatchedChunkIds(new ArrayList<>(matched));
        row.setMissedChunkIds(new ArrayList<>(missed));
        row.setRewriteFallback(rewriteFallback);
        row.setKeywordFallback(keywordFallback);
        row.setRerankFallback(rerankFallback);
        row.setEffectiveQueries(toObjectList(effectiveQueries));
        row.setRecallAtK(metrics.recallAtK());
        row.setPrecisionAtK(metrics.precisionAtK());
        row.setReciprocalRank(metrics.mrr());
        row.setNdcgAtK(metrics.ndcgAtK());
        row.setGenerationScores(new LinkedHashMap<>());
        row.setCreatedAt(LocalDateTime.now());
        resultMapper.insert(row);
        return row;
    }

    /** 提交异步任务并回写 jobId（用更新器避免覆盖工作线程可能已改的状态）。 */
    private void submitRunJob(KnowledgeBase kb, RagEvalRun run) {
        try {
            String title = truncate("RAG 评估：" + kb.getName(), 200);
            AsyncJobVO job = asyncJobService.submit(
                    KnowledgeJobs.RAG_EVAL_RUN, title, run.getId(), "{}");
            String jobId = job == null ? null : job.getId();
            run.setJobId(jobId);
            LambdaUpdateWrapper<RagEvalRun> update = new LambdaUpdateWrapper<>();
            update.eq(RagEvalRun::getId, run.getId()).set(RagEvalRun::getJobId, jobId);
            runMapper.update(null, update);
        } catch (Exception exception) {
            LocalDateTime now = LocalDateTime.now();
            run.setStatus(RagEvalRun.STATUS_FAILED);
            run.setErrorMessage(truncateError("提交评估任务失败：" + exception.getMessage()));
            run.setFinishedAt(now);
            run.setUpdatedAt(now);
            runMapper.updateById(run);
            throw new IllegalStateException("提交评估任务失败：" + exception.getMessage(), exception);
        }
    }

    /** 判断进行中的运行是否已无有效任务：无 jobId、任务行不存在或任务已终态。 */
    private boolean isDeadRun(RagEvalRun run) {
        if (!StringUtils.hasText(run.getJobId())) {
            return true;
        }
        AsyncJob job = asyncJobMapper.selectById(run.getJobId());
        return job == null || AsyncJob.isTerminal(job.getStatus());
    }

    /** 将运行标为 FAILED 并写入终态时间。 */
    private boolean markFailed(RagEvalRun run, String message) {
        LocalDateTime now = LocalDateTime.now();
        run.setStatus(RagEvalRun.STATUS_FAILED);
        run.setErrorMessage(truncateError(message));
        run.setFinishedAt(now);
        run.setUpdatedAt(now);
        runMapper.updateById(run);
        return true;
    }

    /** 通用截断工具。 */
    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    /** 运行参数快照：用于复现结果。 */
    private Map<String, Object> configSnapshot(KnowledgeBase kb, int topK, double threshold, int caseCount,
                                               QueryRewriteMode queryMode, int queryCount,
                                               ResolvedHybrid hybrid, ResolvedRerank rerank) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("kbId", kb.getId());
        snapshot.put("kbName", kb.getName());
        snapshot.put("topK", topK);
        snapshot.put("similarityThreshold", threshold);
        snapshot.put("strategyId", RetrievalRequest.DEFAULT_STRATEGY);
        snapshot.put("scope", KbScope.VECTOR.wireValue());
        snapshot.put("metricVersion", RagRetrievalMetrics.VERSION);
        snapshot.put("caseCount", caseCount);
        snapshot.put("queryMode", queryMode.wireValue());
        snapshot.put("multiQueryCount", queryCount);
        snapshot.put("hybridEnabled", hybrid.enabled());
        snapshot.put("hybridFusion", hybrid.fusion());
        snapshot.put("hybridVectorWeight", hybrid.vectorWeight());
        snapshot.put("hybridKeywordWeight", hybrid.keywordWeight());
        snapshot.put("hybridRrfK", hybrid.rrfK());
        snapshot.put("hybridVectorTopK", hybrid.vectorTopK());
        snapshot.put("hybridKeywordTopK", hybrid.keywordTopK());
        snapshot.put("hybridKeywordMinMatch", hybrid.keywordMinMatch());
        snapshot.put("rerankEnabled", rerank.enabled());
        snapshot.put("rerankCandidateTopK", rerank.candidateTopK());
        snapshot.put("rerankScoreThreshold", rerank.scoreThreshold());
        snapshot.put("rerankModel", rerank.model());
        return snapshot;
    }

    /** 解析评估运行精排配置：单次覆盖优先，否则取知识库默认并统一校验。 */
    private ResolvedRerank resolveRerankOptions(Boolean enabledOverride, Integer candidateTopKOverride,
                                                Double scoreThresholdOverride, KnowledgeBase kb) {
        boolean enabled = enabledOverride != null
                ? enabledOverride
                : KnowledgeBaseSettings.rerankEnabledOrDefault(kb.getRerankEnabled());
        int candidateTopK = candidateTopKOverride != null
                ? candidateTopKOverride
                : KnowledgeBaseSettings.rerankCandidateTopKOrDefault(kb.getRerankCandidateTopK());
        double scoreThreshold = scoreThresholdOverride != null
                ? scoreThresholdOverride
                : KnowledgeBaseSettings.rerankScoreThresholdOrDefault(kb.getRerankScoreThreshold());
        KnowledgeBaseSettings.validateRerankOptions(candidateTopK, scoreThreshold);
        String model = rerankProperties.getModel() == null || rerankProperties.getModel().isBlank()
                ? "qwen3-rerank" : rerankProperties.getModel().trim();
        return new ResolvedRerank(enabled, candidateTopK, scoreThreshold, model);
    }

    /** 写入运行实体的精排配置；未启用时不记录模型名。 */
    private static void applyRerankRun(RagEvalRun run, ResolvedRerank rerank) {
        run.setRerankEnabled(rerank.enabled());
        run.setRerankCandidateTopK(rerank.candidateTopK());
        run.setRerankScoreThreshold(rerank.scoreThreshold());
        run.setRerankModel(rerank.enabled() ? rerank.model() : null);
    }

    /** 解析评估运行混合配置：单次覆盖优先，否则取知识库默认并统一校验。 */
    private ResolvedHybrid resolveHybridOptions(Boolean enabledOverride, String fusionOverride,
                                                Double vectorWeightOverride, Double keywordWeightOverride,
                                                Integer rrfKOverride, Integer vectorTopKOverride,
                                                Integer keywordTopKOverride, Double keywordMinMatchOverride,
                                                KnowledgeBase kb) {
        boolean enabled = enabledOverride != null
                ? enabledOverride
                : KnowledgeBaseSettings.hybridEnabledOrDefault(kb.getHybridEnabled());
        String fusionRaw = StringUtils.hasText(fusionOverride) ? fusionOverride : kb.getHybridFusion();
        String fusion = KnowledgeBaseSettings.normalizeHybridFusion(fusionRaw);
        double vectorWeight = vectorWeightOverride != null
                ? vectorWeightOverride
                : KnowledgeBaseSettings.hybridVectorWeightOrDefault(kb.getHybridVectorWeight());
        double keywordWeight = keywordWeightOverride != null
                ? keywordWeightOverride
                : KnowledgeBaseSettings.hybridKeywordWeightOrDefault(kb.getHybridKeywordWeight());
        int rrfK = rrfKOverride != null
                ? rrfKOverride
                : KnowledgeBaseSettings.hybridRrfKOrDefault(kb.getHybridRrfK());
        int vectorTopK = vectorTopKOverride != null
                ? vectorTopKOverride
                : KnowledgeBaseSettings.hybridVectorTopKOrDefault(kb.getHybridVectorTopK());
        int keywordTopK = keywordTopKOverride != null
                ? keywordTopKOverride
                : KnowledgeBaseSettings.hybridKeywordTopKOrDefault(kb.getHybridKeywordTopK());
        double keywordMinMatch = keywordMinMatchOverride != null
                ? keywordMinMatchOverride
                : KnowledgeBaseSettings.hybridKeywordMinMatchOrDefault(kb.getHybridKeywordMinMatch());
        fusion = KnowledgeBaseSettings.validateHybridOptions(
                fusion, vectorWeight, keywordWeight, rrfK, vectorTopK, keywordTopK, keywordMinMatch);
        return new ResolvedHybrid(enabled, fusion, vectorWeight, keywordWeight,
                rrfK, vectorTopK, keywordTopK, keywordMinMatch);
    }

    /** 把解析后的混合配置写入评估运行实体。 */
    private static void applyHybridRun(RagEvalRun run, ResolvedHybrid hybrid) {
        run.setHybridEnabled(hybrid.enabled());
        run.setHybridFusion(hybrid.fusion());
        run.setHybridVectorWeight(hybrid.vectorWeight());
        run.setHybridKeywordWeight(hybrid.keywordWeight());
        run.setHybridRrfK(hybrid.rrfK());
        run.setHybridVectorTopK(hybrid.vectorTopK());
        run.setHybridKeywordTopK(hybrid.keywordTopK());
        run.setHybridKeywordMinMatch(hybrid.keywordMinMatch());
    }

    /** 解析评估运行查询模式：单次覆盖优先，否则取知识库默认。 */
    private QueryRewriteMode resolveQueryMode(String override, KnowledgeBase kb) {
        String raw = StringUtils.hasText(override)
                ? override
                : KnowledgeBaseSettings.queryModeOrDefault(kb.getQueryMode());
        QueryRewriteMode mode = QueryRewriteMode.fromNullable(raw);
        return mode == null ? QueryRewriteMode.OFF : mode;
    }

    /** 解析评估运行 Multi-Query 变体数：单次覆盖优先，否则取知识库默认。 */
    private int resolveQueryCount(Integer override, KnowledgeBase kb) {
        if (override != null) {
            return override;
        }
        return KnowledgeBaseSettings.multiQueryCountOrDefault(kb.getMultiQueryCount());
    }

    /** 校验并返回知识库。 */
    private KnowledgeBase requireKb(String kbId) {
        if (!StringUtils.hasText(kbId)) {
            throw new IllegalArgumentException("必须绑定知识库");
        }
        KnowledgeBase kb = knowledgeBaseMapper.selectById(kbId.trim());
        if (kb == null) {
            throw new IllegalArgumentException("知识库不存在");
        }
        return kb;
    }

    /** 校验并返回评估运行。 */
    private RagEvalRun requireRun(String runId) {
        if (!StringUtils.hasText(runId)) {
            throw new IllegalArgumentException("评估运行不存在");
        }
        RagEvalRun run = runMapper.selectById(runId.trim());
        if (run == null) {
            throw new IllegalArgumentException("评估运行不存在");
        }
        return run;
    }

    /** 校验评估问题长度与空值。 */
    private String validateQuery(String query) {
        if (!StringUtils.hasText(query)) {
            throw new IllegalArgumentException("query 不能为空");
        }
        String trimmed = query.trim();
        if (trimmed.length() > KnowledgeRetrievalService.MAX_QUERY_CHARS) {
            throw new IllegalArgumentException("query 不能超过 " + KnowledgeRetrievalService.MAX_QUERY_CHARS + " 字");
        }
        return trimmed;
    }

    /** 校验期望 chunk 并回填规范元数据。 */
    private List<RagEvalExpectedChunk> normalizeExpectedChunks(String kbId, List<RagEvalExpectedChunk> chunks) {
        if (chunks == null || chunks.isEmpty()) {
            throw new IllegalArgumentException("期望 chunk 不能为空");
        }
        Set<String> seen = new LinkedHashSet<>();
        List<RagEvalExpectedChunk> normalized = new ArrayList<>(chunks.size());
        for (RagEvalExpectedChunk chunk : chunks) {
            if (chunk == null || !StringUtils.hasText(chunk.getChunkId())) {
                throw new IllegalArgumentException("chunkId 不能为空");
            }
            String chunkId = chunk.getChunkId().trim();
            if (!seen.add(chunkId)) {
                throw new IllegalArgumentException("期望 chunk 不能重复");
            }
            DocumentChunk row = documentChunkMapper.selectById(chunkId);
            if (row == null || !kbId.equals(row.getKbId())) {
                throw new IllegalArgumentException("期望 chunk 不存在或不属于该知识库: " + chunkId);
            }
            DocumentMeta meta = documentMetaMapper.selectById(row.getDocumentId());
            RagEvalExpectedChunk ref = new RagEvalExpectedChunk();
            ref.setChunkId(chunkId);
            ref.setDocumentId(row.getDocumentId());
            ref.setFilename(meta == null ? null : meta.getFilename());
            ref.setPosition(row.getPosition());
            normalized.add(ref);
        }
        return normalized;
    }

    /** 解析运行对比的单指标差值。 */
    private RagEvalMetricDelta delta(Double base, Double target) {
        double b = value(base);
        double t = value(target);
        RagEvalMetricDelta delta = new RagEvalMetricDelta();
        delta.setBase(b);
        delta.setTarget(t);
        delta.setDelta(t - b);
        return delta;
    }

    /** 空 Double 视为 0。 */
    private static double value(Double value) {
        return value == null ? 0 : value;
    }

    /** 实体转用例视图。 */
    private RagEvalCaseView toCaseView(RagEvalCase row) {
        RagEvalCaseView view = new RagEvalCaseView();
        view.setId(row.getId());
        view.setKbId(row.getKbId());
        view.setQuery(row.getQuery());
        view.setGroundTruthAnswer(row.getGroundTruthAnswer());
        view.setExpectedChunks(parseExpected(row.getExpectedChunks()));
        view.setCreatedAt(row.getCreatedAt());
        view.setUpdatedAt(row.getUpdatedAt());
        return view;
    }

    /** 实体转运行摘要视图。 */
    private RagEvalRunSummaryView toSummaryView(RagEvalRun run) {
        RagEvalRunSummaryView view = new RagEvalRunSummaryView();
        view.setId(run.getId());
        view.setKbId(run.getKbId());
        view.setJobId(run.getJobId());
        view.setStatus(run.getStatus());
        view.setStrategyId(run.getStrategyId());
        view.setTopK(run.getTopK() == null ? 0 : run.getTopK());
        view.setSimilarityThreshold(run.getSimilarityThreshold() == null ? 0 : run.getSimilarityThreshold());
        view.setMetricVersion(run.getMetricVersion());
        view.setCaseCount(run.getCaseCount() == null ? 0 : run.getCaseCount());
        view.setQueryMode(run.getQueryMode() == null ? QueryRewriteMode.OFF.wireValue() : run.getQueryMode());
        view.setMultiQueryCount(run.getMultiQueryCount() == null
                ? KnowledgeBaseSettings.DEFAULT_MULTI_QUERY_COUNT : run.getMultiQueryCount());
        view.setQueryFallbackCount(run.getQueryFallbackCount() == null ? 0 : run.getQueryFallbackCount());
        view.setKeywordFallbackCount(run.getKeywordFallbackCount() == null ? 0 : run.getKeywordFallbackCount());
        view.setHybridEnabled(Boolean.TRUE.equals(run.getHybridEnabled()));
        view.setHybridFusion(KnowledgeBaseSettings.normalizeHybridFusion(run.getHybridFusion()));
        view.setHybridVectorWeight(KnowledgeBaseSettings.hybridVectorWeightOrDefault(
                run.getHybridVectorWeight()));
        view.setHybridKeywordWeight(KnowledgeBaseSettings.hybridKeywordWeightOrDefault(
                run.getHybridKeywordWeight()));
        view.setHybridRrfK(KnowledgeBaseSettings.hybridRrfKOrDefault(run.getHybridRrfK()));
        view.setHybridVectorTopK(KnowledgeBaseSettings.hybridVectorTopKOrDefault(run.getHybridVectorTopK()));
        view.setHybridKeywordTopK(KnowledgeBaseSettings.hybridKeywordTopKOrDefault(run.getHybridKeywordTopK()));
        view.setHybridKeywordMinMatch(KnowledgeBaseSettings.hybridKeywordMinMatchOrDefault(
                run.getHybridKeywordMinMatch()));
        view.setRerankEnabled(Boolean.TRUE.equals(run.getRerankEnabled()));
        view.setRerankCandidateTopK(KnowledgeBaseSettings.rerankCandidateTopKOrDefault(
                run.getRerankCandidateTopK()));
        view.setRerankScoreThreshold(KnowledgeBaseSettings.rerankScoreThresholdOrDefault(
                run.getRerankScoreThreshold()));
        view.setRerankModel(run.getRerankModel());
        view.setRerankFallbackCount(run.getRerankFallbackCount() == null ? 0 : run.getRerankFallbackCount());
        view.setRecallAtK(run.getRecallAtK());
        view.setPrecisionAtK(run.getPrecisionAtK());
        view.setMrr(run.getMrr());
        view.setNdcgAtK(run.getNdcgAtK());
        view.setErrorMessage(run.getErrorMessage());
        view.setCreatedAt(run.getCreatedAt());
        view.setStartedAt(run.getStartedAt());
        view.setFinishedAt(run.getFinishedAt());
        return view;
    }

    /** 实体转单题结果视图。 */
    private RagEvalCaseResultView toResultView(RagEvalCaseResult row) {
        RagEvalCaseResultView view = new RagEvalCaseResultView();
        view.setId(row.getId());
        view.setRunId(row.getRunId());
        view.setCaseId(row.getCaseId());
        view.setSequenceNo(row.getSequenceNo() == null ? 0 : row.getSequenceNo());
        view.setQuery(row.getQuery());
        view.setGroundTruthAnswer(row.getGroundTruthAnswer());
        view.setExpectedChunks(parseExpected(row.getExpectedChunks()));
        view.setHits(parseHits(row.getHits()));
        view.setHitCount(row.getHitCount() == null ? 0 : row.getHitCount());
        view.setMatchedChunkIds(parseStringList(row.getMatchedChunkIds()));
        view.setMissedChunkIds(parseStringList(row.getMissedChunkIds()));
        view.setRewriteFallback(Boolean.TRUE.equals(row.getRewriteFallback()));
        view.setKeywordFallback(Boolean.TRUE.equals(row.getKeywordFallback()));
        view.setRerankFallback(Boolean.TRUE.equals(row.getRerankFallback()));
        view.setEffectiveQueries(parseStringList(row.getEffectiveQueries()));
        view.setRecallAtK(value(row.getRecallAtK()));
        view.setPrecisionAtK(value(row.getPrecisionAtK()));
        view.setReciprocalRank(value(row.getReciprocalRank()));
        view.setNdcgAtK(value(row.getNdcgAtK()));
        view.setErrorMessage(row.getErrorMessage());
        view.setCreatedAt(row.getCreatedAt());
        return view;
    }

    /** 契约列表转 JSONB 存储的 List<Object>。 */
    private List<Object> toObjectList(Object value) {
        if (value == null) {
            return new ArrayList<>();
        }
        return objectMapper.convertValue(value, new TypeReference<List<Object>>() {
        });
    }

    /** JSONB 列表转期望 chunk 模型。 */
    private List<RagEvalExpectedChunk> parseExpected(List<Object> rows) {
        if (rows == null || rows.isEmpty()) {
            return new ArrayList<>();
        }
        return objectMapper.convertValue(rows, new TypeReference<List<RagEvalExpectedChunk>>() {
        });
    }

    /** JSONB 列表转命中模型。 */
    private List<RetrievalHit> parseHits(List<Object> rows) {
        if (rows == null || rows.isEmpty()) {
            return new ArrayList<>();
        }
        return objectMapper.convertValue(rows, new TypeReference<List<RetrievalHit>>() {
        });
    }

    /** JSONB 列表转字符串列表。 */
    private List<String> parseStringList(List<Object> rows) {
        if (rows == null || rows.isEmpty()) {
            return new ArrayList<>();
        }
        return objectMapper.convertValue(rows, new TypeReference<List<String>>() {
        });
    }

    /** 截断错误信息，避免撑爆 TEXT 字段/日志。 */
    private static String truncateError(String message) {
        if (!StringUtils.hasText(message)) {
            return "评估失败";
        }
        String trimmed = message.trim();
        return trimmed.length() <= ERROR_MAX_CHARS ? trimmed : trimmed.substring(0, ERROR_MAX_CHARS);
    }

    /** 已解析并校验的评估运行混合检索配置。 */
    private record ResolvedHybrid(boolean enabled, String fusion, double vectorWeight,
                                  double keywordWeight, int rrfK, int vectorTopK,
                                  int keywordTopK, double keywordMinMatch) {
    }

    /** 已解析并校验的评估运行精排配置。 */
    private record ResolvedRerank(boolean enabled, int candidateTopK, double scoreThreshold, String model) {
    }
}
