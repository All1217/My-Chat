package com.mychat.apps.roleplay.creation.workspace;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.apps.roleplay.entity.po.RoleplayWorkspaceImport;
import com.mychat.apps.roleplay.entity.po.RoleplayWorkspaceNode;
import com.mychat.apps.roleplay.mapper.RoleplayWorkspaceImportMapper;
import com.mychat.job.AsyncJobService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** 工作区导入固定 Workflow：结构 → Map(并行) → Reduce(卡/世界书) → 校验/Reviewer → 结果落库。 */
@Slf4j
@Service
public class RoleplayWorkspaceOrchestrator {

    private static final String PHASE_STRUCTURING = "STRUCTURING";
    private static final String PHASE_SUMMARIZING = "SUMMARIZING";
    private static final String PHASE_SYNTHESIZING = "SYNTHESIZING";
    private static final String PHASE_REVIEWING = "REVIEWING";
    private static final String PHASE_DONE = "DONE";
    private static final String PHASE_FAILED = "FAILED";

    private final RoleplayWorkspaceImportMapper importMapper;
    private final RoleplayWorkspaceNodeService nodeService;
    private final RoleplayWorkspaceTextService textService;
    private final RoleplayWorkspaceMapService mapService;
    private final RoleplayWorkspaceSynthesizeService synthesizeService;
    private final RoleplayWorkspaceValidateService validateService;
    private final RoleplayWorkspaceAggregator aggregator;
    private final RoleplayWorkspaceProperties properties;
    private final ObjectMapper objectMapper;
    private final AsyncJobService asyncJobService;

    /** 注入工作区流水线依赖。 */
    public RoleplayWorkspaceOrchestrator(RoleplayWorkspaceImportMapper importMapper,
                                         RoleplayWorkspaceNodeService nodeService,
                                         RoleplayWorkspaceTextService textService,
                                         RoleplayWorkspaceMapService mapService,
                                         RoleplayWorkspaceSynthesizeService synthesizeService,
                                         RoleplayWorkspaceValidateService validateService,
                                         RoleplayWorkspaceAggregator aggregator,
                                         RoleplayWorkspaceProperties properties,
                                         ObjectMapper objectMapper,
                                         @Lazy AsyncJobService asyncJobService) {
        this.importMapper = importMapper;
        this.nodeService = nodeService;
        this.textService = textService;
        this.mapService = mapService;
        this.synthesizeService = synthesizeService;
        this.validateService = validateService;
        this.aggregator = aggregator;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.asyncJobService = asyncJobService;
    }

    /** 执行任务：成功/失败均写回 import 状态；失败原因可读（≤1000 字）。 */
    public void run(String importId) {
        run(importId, null);
    }

    /** 执行任务（带 async_job ID，用于同步通用任务进度）。 */
    public void run(String importId, String asyncJobId) {
        RoleplayWorkspaceImport row = importMapper.selectById(importId);
        if (row == null) {
            throw new IllegalArgumentException("导入任务不存在：" + importId);
        }
        if ("SUCCEEDED".equals(row.getStatus())) {
            return;
        }
        ProgressTracker tracker = new ProgressTracker();
        tracker.importRow = row;
        tracker.jobId = StringUtils.hasText(asyncJobId) ? asyncJobId : row.getJobId();
        try {
            row.setStatus("RUNNING");
            row.setErrorMessage(null);
            row.setUpdatedAt(LocalDateTime.now());
            importMapper.updateById(row);
            RoleplayWorkspaceManifest manifest = readJson(row.getManifestJson(),
                    RoleplayWorkspaceManifest.class);
            RoleplayWorkspaceConfig config = readJson(row.getConfigJson(),
                    RoleplayWorkspaceConfig.class);
            if (manifest == null || manifest.chapters() == null || manifest.chapters().isEmpty()) {
                throw new IllegalArgumentException("工作区清单为空，请重新扫描目录");
            }
            if (config == null) {
                config = new RoleplayWorkspaceConfig(manifest.sourcePath(), manifest.collectionId(),
                        manifest.includeExtras(), null, null, properties.getDepth(),
                        properties.isAutoKb(), false);
            }

            // 1. 解析、切块、采样（确定性）
            tracker.phase = PHASE_STRUCTURING;
            tracker.setStep("structure", "RUNNING", "解析章节与切块");
            tracker.chaptersTotal = manifest.chapters().size();
            saveProgress(importId, row, tracker);
            RoleplayWorkspaceTextService.ParsedContent content = textService.parse(manifest);
            if (content.chapters().isEmpty()) {
                throw new IllegalArgumentException("未解析出可用章节文本，请检查目录资料");
            }
            if (content.totalChars() > properties.getMaxTotalChars()) {
                throw new IllegalArgumentException("有效文本约 " + content.totalChars()
                        + " 字符，超过上限 " + properties.getMaxTotalChars());
            }
            RoleplayWorkspaceTextService.SamplingResult sampling = textService.sample(
                    manifest, content, config.depth());
            tracker.mapTotal = sampling.chunks().size();
            tracker.coverageNote = "深度=" + sampling.effectiveDepth() + "，采样 "
                    + sampling.sampledChars() + "/" + sampling.totalChars() + " 字符";
            tracker.setStep("structure", "SUCCEEDED", content.chapters().size() + " 章 / "
                    + sampling.totalChunks() + " 块（选中 " + sampling.chunks().size() + " 块）");
            tracker.warnings.addAll(content.warnings());
            tracker.warnings.addAll(sampling.warnings());
            saveProgress(importId, row, tracker);

            // 2. Map：可并行、有限重试、按节点 Checkpoint 复用
            tracker.phase = PHASE_SUMMARIZING;
            tracker.setStep("map", "RUNNING", "局部抽取中");
            saveProgress(importId, row, tracker);
            MapResult mapResult = runMap(importId, sampling, tracker);
            tracker.failedChapters = mapResult.failedChapters();
            validateChapterSuccess(sampling, mapResult);
            tracker.chaptersDone = mapResult.successChapters();
            tracker.setStep("map", "SUCCEEDED", "成功 " + mapResult.mapResults().size() + "/"
                    + sampling.chunks().size() + " 块；失败章节 " + mapResult.failedChapters().size());
            saveProgress(importId, row, tracker);

            // 3. 聚合 + 目标角色
            List<RoleplayWorkspaceArcDigest> digests = aggregator.aggregate(
                    manifest, content, sampling.chunks(), mapResult.mapResults(),
                    mapResult.failedChunkKeys());
            RoleplayWorkspaceAggregator.TargetChoice targetChoice = aggregator.chooseTarget(
                    digests, config.targetCharacter(), config.targetAliases());
            if (!StringUtils.hasText(targetChoice.chosen())) {
                throw new IllegalArgumentException("未能从资料中识别出目标角色，请指定角色名后重试");
            }
            if (StringUtils.hasText(config.targetCharacter()) && targetChoice.requestedUnmatched()) {
                throw new IllegalArgumentException("未在资料中匹配到指定角色「" + config.targetCharacter()
                        + "」；候选角色：" + String.join("、", targetChoice.candidates())
                        + "。请补充别名或确认角色名后重试（Map 结果已保存，重试会复用）");
            }
            if (targetChoice.warning() != null) {
                tracker.warnings.add(targetChoice.warning());
            }
            String initialArc = manifest.arcs() == null || manifest.arcs().isEmpty()
                    ? "ALL" : manifest.arcs().get(0).id();
            RoleplayWorkspaceArcDigest initialDigest = digests.stream()
                    .filter(d -> d.id().equals(initialArc)).findFirst()
                    .orElse(digests.get(0));
            String initialDigestJson = aggregator.digestJson(
                    initialDigest, Math.max(2000, properties.getReduceMaxChars()));
            String allArcsJson = aggregator.arcsJson(digests, Math.max(4000, properties.getReduceMaxChars()));
            List<RoleplayWorkspacePayload.ArcView> arcViews = buildArcViews(manifest, digests, null);

            // 4. Reduce E1：角色卡（仅初始篇章证据）
            tracker.phase = PHASE_SYNTHESIZING;
            tracker.setStep("card", "RUNNING", "生成角色卡");
            saveProgress(importId, row, tracker);
            String notes = content.notesText();
            String cardHash = hash(RoleplayWorkspaceSynthesizeService.PROMPT_VERSION + "|card|"
                    + targetChoice.chosen() + "|" + initialDigestJson + "|"
                    + RoleplayWorkspaceTextUtils.truncate(notes, 6000));
            RoleplayWorkspaceSynthesisPayload.CardResult cardResult = callWithCheckpoint(
                    importId, "reduce:card", RoleplayWorkspaceSynthesizeService.PROMPT_VERSION,
                    cardHash, RoleplayWorkspaceSynthesisPayload.CardResult.class,
                    () -> synthesizeService.generateCard(initialDigestJson, targetChoice.chosen(), notes));
            tracker.setStep("card", "SUCCEEDED", "角色：" + cardResult.card().name());
            saveProgress(importId, row, tracker);

            // 5. Reduce E2：世界书 + 各 arc 摘要
            tracker.setStep("lorebook", "RUNNING", "生成世界书与篇章摘要");
            saveProgress(importId, row, tracker);
            List<RoleplayWorkspacePayload.ArcView> placeholderArcs = arcViews;
            // 5.1 E2a：各 arc 摘要 + ALL 全局条目（小输出）
            String overviewHash = hash(RoleplayWorkspaceSynthesizeService.PROMPT_VERSION + "|overview|"
                    + targetChoice.chosen() + "|" + allArcsJson + "|" + initialArc);
            RoleplayWorkspaceSynthesisPayload.OverviewResult overviewResult = callWithCheckpoint(
                    importId, "reduce:overview", RoleplayWorkspaceSynthesizeService.PROMPT_VERSION,
                    overviewHash, RoleplayWorkspaceSynthesisPayload.OverviewResult.class,
                    () -> synthesizeService.generateOverview(allArcsJson, placeholderArcs,
                            targetChoice.chosen()));
            arcViews = buildArcViews(manifest, digests, overviewResult.arcSummaries());
            List<RoleplayWorkspacePayload.LorebookEntry> mergedEntries =
                    new ArrayList<>(overviewResult.lorebookEntries());
            // 5.2 E2b：按 arc 分批生成专属条目；每批独立 Checkpoint，失败批次可单独重试
            List<RoleplayWorkspacePayload.ArcView> allArcViews = arcViews;
            Map<String, RoleplayWorkspaceArcDigest> digestByArc = new java.util.HashMap<>();
            for (RoleplayWorkspaceArcDigest digest : digests) {
                digestByArc.put(digest.id(), digest);
            }
            int batchArcs = Math.max(1, properties.getLorebookBatchArcs());
            int batchCount = (allArcViews.size() + batchArcs - 1) / batchArcs;
            String loreHash = overviewHash;
            for (int batchIndex = 0; batchIndex < batchCount; batchIndex++) {
                int from = batchIndex * batchArcs;
                int to = Math.min(allArcViews.size(), from + batchArcs);
                List<RoleplayWorkspacePayload.ArcView> batchViews = allArcViews.subList(from, to);
                List<String> batchIds = batchViews.stream().map(RoleplayWorkspacePayload.ArcView::id).toList();
                List<RoleplayWorkspaceArcDigest> batchDigests = batchIds.stream()
                        .map(digestByArc::get).filter(java.util.Objects::nonNull).toList();
                String batchJson = aggregator.arcsJson(batchDigests,
                        Math.max(4000, properties.getReduceMaxChars()));
                final List<RoleplayWorkspacePayload.ArcView> finalBatchViews = new ArrayList<>(batchViews);
                tracker.setStep("lorebook", "RUNNING",
                        "生成世界书批次 " + (batchIndex + 1) + "/" + batchCount + "（" + String.join("、", batchIds) + "）");
                saveProgress(importId, row, tracker);
                String batchHash = hash(RoleplayWorkspaceSynthesizeService.PROMPT_VERSION + "|batch|"
                        + targetChoice.chosen() + "|" + String.join(",", batchIds) + "|" + batchJson);
                try {
                    RoleplayWorkspaceSynthesisPayload.LorebookBatchResult batchResult = callWithCheckpoint(
                            importId, "reduce:lorebook:batch:" + batchIndex,
                            RoleplayWorkspaceSynthesizeService.PROMPT_VERSION, batchHash,
                            RoleplayWorkspaceSynthesisPayload.LorebookBatchResult.class,
                            () -> synthesizeService.generateLorebookBatch(batchJson, finalBatchViews,
                                    targetChoice.chosen()));
                    if (batchResult.lorebookEntries() != null) {
                        mergedEntries.addAll(batchResult.lorebookEntries());
                    }
                    loreHash = hash(loreHash + "|" + batchHash + "|" + writeJson(batchResult));
                } catch (Exception batchException) {
                    throw new IllegalStateException("世界书批次 " + (batchIndex + 1) + "/" + batchCount
                            + " 生成失败（" + String.join("、", batchIds) + "）：" + batchException.getMessage()
                            + "；已成功节点已保存，重试只会重跑失败批次");
                }
            }
            tracker.setStep("lorebook", "SUCCEEDED",
                    "世界书条目 " + mergedEntries.size() + " 条 / " + arcViews.size() + " 个篇章 / "
                            + batchCount + " 个批次");
            saveProgress(importId, row, tracker);

            // 6. 确定性校验 + 自检
            int mapCalls = mapResult.mapResults().size();
            RoleplayWorkspacePayload rawPayload = new RoleplayWorkspacePayload(
                    cardResult.card(), mergedEntries, arcViews, initialArc,
                    targetChoice.chosen(), targetChoice.candidates(),
                    new RoleplayWorkspacePayload.SelfCheck(sampling.effectiveDepth(),
                            sampling.totalChars(), sampling.sampledChars(), coveragePercent(sampling),
                            mapResult.failedChapters(), new ArrayList<>(tracker.warnings),
                            List.of(), false),
                    new RoleplayWorkspacePayload.Coverage(sampling.effectiveDepth(),
                            sampling.requestedDepth(), sampling.totalChars(), sampling.sampledChars(),
                            mapCalls, sampling.totalChunks(), sampling.chunks().size(),
                            mapResult.failedChunkKeys().size(), coveragePercent(sampling)));
            RoleplayWorkspacePayload validated = validateService.validate(
                    rawPayload, content, manifest, sampling, mapResult.failedChapters(),
                    new ArrayList<>(tracker.warnings));
            tracker.warnings.clear();
            tracker.warnings.addAll(validated.selfCheck().warnings());

            // 7. 独立 Reviewer（失败降级为 warning，不阻断交付）
            if (properties.isReviewEnabled()) {
                tracker.phase = PHASE_REVIEWING;
                tracker.setStep("review", "RUNNING", "独立校验");
                saveProgress(importId, row, tracker);
                try {
                    String reviewHash = hash(RoleplayWorkspaceSynthesizeService.REVIEW_PROMPT_VERSION + "|review|"
                            + cardHash + "|" + loreHash);
                    final RoleplayWorkspacePayload reviewTarget = validated;
                    RoleplayWorkspaceSynthesisPayload.ReviewResult reviewResult = callWithCheckpoint(
                            importId, "review", RoleplayWorkspaceSynthesizeService.REVIEW_PROMPT_VERSION,
                            reviewHash, RoleplayWorkspaceSynthesisPayload.ReviewResult.class,
                            () -> {
                                RoleplayWorkspaceSynthesisPayload.ReviewResult r =
                                        new RoleplayWorkspaceSynthesisPayload.ReviewResult(
                                                synthesizeService.review(reviewTarget, initialDigestJson));
                                return r;
                            });
                    validated = validateService.applyReview(validated, reviewResult.issues());
                    tracker.setStep("review", "SUCCEEDED",
                            "问题 " + validated.selfCheck().issues().size() + " 项");
                } catch (Exception exception) {
                    log.warn("Reviewer 校验失败，跳过（importId={}）：{}", importId, exception.getMessage());
                    tracker.warnings.add("Reviewer 校验失败，已跳过：" + exception.getMessage());
                    tracker.setStep("review", "SKIPPED", "校验失败已跳过");
                }
            } else {
                tracker.setStep("review", "SKIPPED", "未开启");
            }

            // 8. 写成功结果
            row.setResultJson(writeJson(validated));
            row.setStatus("SUCCEEDED");
            row.setErrorMessage(null);
            row.setFinishedAt(LocalDateTime.now());
            row.setUpdatedAt(LocalDateTime.now());
            tracker.phase = PHASE_DONE;
            row.setProgressJson(writeJson(tracker.toProgress()));
            importMapper.updateById(row);
            tracker.forcePublish = true;
            publishJobProgress(tracker);
        } catch (Exception exception) {
            String message = exception.getMessage() == null
                    ? exception.getClass().getSimpleName() : exception.getMessage();
            message = RoleplayWorkspaceTextUtils.truncate(message, 1000);
            log.warn("工作区导入生成失败 importId={}: {}", importId, message);
            tracker.phase = PHASE_FAILED;
            tracker.failRunningStep(message);
            row.setStatus("FAILED");
            row.setErrorMessage(message);
            row.setFinishedAt(LocalDateTime.now());
            row.setUpdatedAt(LocalDateTime.now());
            row.setProgressJson(writeJson(tracker.toProgress()));
            importMapper.updateById(row);
            tracker.forcePublish = true;
            publishJobProgress(tracker);
        }
    }

    /** 并行执行 Map：复用可复用节点；失败重试；超时/超限整单失败。 */
    private MapResult runMap(String importId, RoleplayWorkspaceTextService.SamplingResult sampling,
                             ProgressTracker tracker) {
        List<RoleplayWorkspaceTextService.Chunk> chunks = sampling.chunks();
        Map<String, RoleplayWorkspaceMapPayload> results = new java.util.LinkedHashMap<>();
        Set<String> failedKeys = new LinkedHashSet<>();
        List<RoleplayWorkspaceTextService.Chunk> pending = new ArrayList<>();
        Set<String> reusableKeys = new HashSet<>();
        for (RoleplayWorkspaceTextService.Chunk chunk : chunks) {
            String nodeKey = mapNodeKey(chunk);
            String inputHash = mapInputHash(chunk);
            RoleplayWorkspaceNode existing = nodeService.find(importId, nodeKey);
            if (nodeService.reusable(existing, RoleplayWorkspaceMapService.PROMPT_VERSION, inputHash)) {
                try {
                    results.put(RoleplayWorkspaceAggregator.key(chunk), objectMapper.readValue(
                            existing.getArtifactJson(), RoleplayWorkspaceMapPayload.class));
                    reusableKeys.add(RoleplayWorkspaceAggregator.key(chunk));
                    tracker.mapDone++;
                } catch (Exception exception) {
                    log.warn("Map 节点产物解析失败，重新生成 key={}: {}", nodeKey, exception.getMessage());
                    pending.add(chunk);
                }
            } else {
                pending.add(chunk);
            }
        }
        if (!reusableKeys.isEmpty()) {
            saveProgress(importId, tracker.importRow, tracker);
        }
        if (!pending.isEmpty()) {
            int concurrency = Math.max(1, properties.getMapConcurrency());
            int maxAttempts = Math.max(1, properties.getMaxRetries() + 1);
            ExecutorService taskPool = Executors.newFixedThreadPool(
                    Math.min(concurrency, pending.size()), r -> {
                        Thread t = new Thread(r, "rpws-map-task");
                        t.setDaemon(true);
                        return t;
                    });
            ExecutorService callPool = Executors.newFixedThreadPool(concurrency, r -> {
                Thread t = new Thread(r, "rpws-map-call");
                t.setDaemon(true);
                return t;
            });
            try {
                CompletionService<ChunkOutcome> completion = new ExecutorCompletionService<>(taskPool);
                for (RoleplayWorkspaceTextService.Chunk chunk : pending) {
                    completion.submit(() -> mapOne(importId, chunk, callPool, maxAttempts));
                }
                long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(
                        Math.max(10, properties.getJobTimeoutSeconds()));
                int completed = 0;
                while (completed < pending.size()) {
                    long remaining = deadline - System.nanoTime();
                    if (remaining <= 0) {
                        throw new IllegalStateException("局部抽取超时（超过 "
                                + properties.getJobTimeoutSeconds() + " 秒），已完成的节点已保存，可重试");
                    }
                    Future<ChunkOutcome> future = completion.poll(remaining, TimeUnit.NANOSECONDS);
                    if (future == null) {
                        throw new IllegalStateException("局部抽取超时，可重试继续");
                    }
                    ChunkOutcome outcome = future.get();
                    completed++;
                    tracker.mapDone++;
                    if (outcome.payload() != null) {
                        results.put(RoleplayWorkspaceAggregator.key(outcome.chunk()), outcome.payload());
                    } else {
                        failedKeys.add(RoleplayWorkspaceAggregator.key(outcome.chunk()));
                    }
                    saveProgress(importId, organizerRow(tracker), tracker);
                }
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("局部抽取被中断");
            } catch (Exception exception) {
                if (exception instanceof IllegalStateException ise) {
                    throw ise;
                }
                throw new IllegalStateException("局部抽取失败：" + exception.getMessage());
            } finally {
                taskPool.shutdownNow();
                callPool.shutdownNow();
            }
        }
        // 统计失败/成功章节
        Set<String> sampledChapters = new LinkedHashSet<>();
        Set<String> successChapters = new LinkedHashSet<>();
        for (RoleplayWorkspaceTextService.Chunk chunk : chunks) {
            sampledChapters.add(chunk.chapterId());
            if (results.containsKey(RoleplayWorkspaceAggregator.key(chunk))) {
                successChapters.add(chunk.chapterId());
            }
        }
        List<String> failedChapters = sampledChapters.stream()
                .filter(c -> !successChapters.contains(c)).toList();
        return new MapResult(results, failedKeys, failedChapters, successChapters.size());
    }

    /** 单块 Map 调用：复用/重试/超时；返回成功 payload 或失败结果。 */
    private ChunkOutcome mapOne(String importId, RoleplayWorkspaceTextService.Chunk chunk,
                                ExecutorService callPool, int maxAttempts) {
        String nodeKey = mapNodeKey(chunk);
        String inputHash = mapInputHash(chunk);
        long timeoutSeconds = Math.max(5, properties.getCallTimeoutSeconds());
        String lastError = "未知错误";
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            RoleplayWorkspaceNode node = nodeService.start(importId, nodeKey,
                    RoleplayWorkspaceMapService.PROMPT_VERSION, inputHash, attempt);
            Future<RoleplayWorkspaceMapPayload> call = callPool.submit(() -> mapService.summarize(chunk));
            try {
                RoleplayWorkspaceMapPayload payload = call.get(timeoutSeconds, TimeUnit.SECONDS);
                if (payload == null) {
                    throw new IllegalStateException("Map 返回空结果");
                }
                nodeService.markSuccess(node, writeJson(payload), attempt);
                return new ChunkOutcome(chunk, payload, null);
            } catch (TimeoutException exception) {
                call.cancel(true);
                lastError = "Map 调用超时（" + timeoutSeconds + " 秒）";
            } catch (Exception exception) {
                Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                lastError = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
                if (exception instanceof InterruptedException) {
                    Thread.currentThread().interrupt();
                    lastError = "Map 调用被中断";
                }
                RoleplayWorkspaceModelOutputException outputException = findOutputException(exception);
                if (outputException != null && outputException.isTruncated()) {
                    // 输出被截断是确定性失败，原样重试同一请求只会浪费 token
                    nodeService.markFailed(node, lastError, attempt);
                    return new ChunkOutcome(chunk, null, lastError);
                }
            }
            if (attempt == maxAttempts) {
                nodeService.markFailed(node, lastError, attempt);
            }
        }
        return new ChunkOutcome(chunk, null, lastError);
    }

    /** 至少 60% 采样章节成功，且至少有一个 Map 结果，否则整单失败。 */
    private void validateChapterSuccess(RoleplayWorkspaceTextService.SamplingResult sampling,
                                        MapResult mapResult) {
        if (mapResult.mapResults().isEmpty()) {
            throw new IllegalStateException("局部抽取全部失败：" + lastErrorHint(mapResult));
        }
        Set<String> sampled = new LinkedHashSet<>();
        for (var chunk : sampling.chunks()) {
            sampled.add(chunk.chapterId());
        }
        if (!sampled.isEmpty() && mapResult.successChapters() * 100 < sampled.size() * 60) {
            throw new IllegalStateException("局部抽取成功章节过少（" + mapResult.successChapters()
                    + "/" + sampled.size() + "），请重试；已成功节点会复用");
        }
    }

    private String lastErrorHint(MapResult result) {
        return result.failedChunkKeys().isEmpty() ? "无可用块" : "失败块 " + result.failedChunkKeys().size();
    }

    /** 带 Checkpoint 复用的单次/重试 LLM 调用（Reduce / Reviewer）。 */
    private <T> T callWithCheckpoint(String importId, String nodeKey, String promptVersion,
                                     String inputHash, Class<T> type, Supplier<T> call) {
        RoleplayWorkspaceNode existing = nodeService.find(importId, nodeKey);
        if (nodeService.reusable(existing, promptVersion, inputHash)) {
            try {
                return objectMapper.readValue(existing.getArtifactJson(), type);
            } catch (Exception exception) {
                log.warn("节点产物解析失败，重新调用 key={}: {}", nodeKey, exception.getMessage());
            }
        }
        int maxAttempts = Math.max(1, properties.getMaxRetries() + 1);
        long timeout = Math.max(5, properties.getCallTimeoutSeconds());
        String lastError = "未知错误";
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            RoleplayWorkspaceNode node = nodeService.start(importId, nodeKey, promptVersion, inputHash, attempt);
            try {
                T value = CompletableFuture.supplyAsync(call)
                        .orTimeout(timeout, TimeUnit.SECONDS).join();
                if (value == null) {
                    throw new IllegalStateException("模型返回空结果");
                }
                nodeService.markSuccess(node, writeJson(value), attempt);
                return value;
            } catch (Exception exception) {
                Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                lastError = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
                RoleplayWorkspaceModelOutputException outputException = findOutputException(exception);
                if (outputException != null && outputException.isTruncated()) {
                    nodeService.markFailed(node, lastError, attempt);
                    throw new IllegalStateException(nodeKey + " 失败：" + lastError + "（输出被截断，未做无意义重试）");
                }
                if (attempt == maxAttempts) {
                    nodeService.markFailed(node, lastError, attempt);
                }
            }
        }
        throw new IllegalStateException(nodeKey + " 失败：" + lastError);
    }

    /** 把 L2 的 arcSummaries 合并到 manifest arcs，生成前端/保存用 arc 视图。 */
    private List<RoleplayWorkspacePayload.ArcView> buildArcViews(
            RoleplayWorkspaceManifest manifest, List<RoleplayWorkspaceArcDigest> digests,
            List<RoleplayWorkspaceSynthesisPayload.ArcSummary> summaries) {
        Map<String, RoleplayWorkspaceSynthesisPayload.ArcSummary> summaryMap = new java.util.HashMap<>();
        if (summaries != null) {
            for (var s : summaries) {
                summaryMap.put(s.arcId(), s);
            }
        }
        Map<String, RoleplayWorkspaceArcDigest> digestMap = new java.util.HashMap<>();
        for (var d : digests) {
            digestMap.put(d.id(), d);
        }
        List<RoleplayWorkspacePayload.ArcView> arcs = new ArrayList<>();
        if (manifest.arcs() == null) {
            return arcs;
        }
        for (var arc : manifest.arcs()) {
            var s = summaryMap.get(arc.id());
            var d = digestMap.get(arc.id());
            String summary = s != null && StringUtils.hasText(s.summary()) ? s.summary()
                    : d == null ? "" : d.summary();
            String keyState = s != null && StringUtils.hasText(s.keyState()) ? s.keyState()
                    : d == null ? "" : "样本块 " + d.coveredChunks().size() + "，失败块 " + d.failedChunks().size();
            arcs.add(new RoleplayWorkspacePayload.ArcView(
                    arc.id(), arc.label(), arc.order(), arc.sourceChapters(), summary, keyState,
                    s == null || s.knowledgeBoundary() == null ? List.of() : s.knowledgeBoundary(),
                    (int) Math.min(Integer.MAX_VALUE, arc.charCount())));
        }
        return arcs;
    }

    private void saveProgress(String importId, RoleplayWorkspaceImport row, ProgressTracker tracker) {
        if (row == null) {
            row = importMapper.selectById(importId);
        }
        if (row == null) {
            return;
        }
        tracker.importRow = row;
        row.setProgressJson(writeJson(tracker.toProgress()));
        row.setUpdatedAt(LocalDateTime.now());
        importMapper.updateById(row);
        publishJobProgress(tracker);
    }

    /** 同步通用异步任务进度（节流：步骤变化或 1 秒一次），失败不阻断主流程。 */
    private void publishJobProgress(ProgressTracker tracker) {
        if (!StringUtils.hasText(tracker.jobId)) {
            return;
        }
        long now = System.currentTimeMillis();
        if (!tracker.forcePublish && now - tracker.lastPublishAt < 1000) {
            return;
        }
        tracker.forcePublish = false;
        tracker.lastPublishAt = now;
        int percent = jobPercent(tracker);
        tracker.lastPercent = Math.max(tracker.lastPercent, percent);
        String step = currentStepText(tracker);
        String detail = StringUtils.hasText(tracker.coverageNote) ? tracker.coverageNote
                : (tracker.warnings.isEmpty() ? "" : tracker.warnings.get(0));
        try {
            asyncJobService.updateProgress(tracker.jobId, tracker.lastPercent, step, detail);
        } catch (Exception exception) {
            log.debug("同步异步任务进度失败 jobId={}: {}", tracker.jobId, exception.getMessage());
        }
    }

    /** 按阶段/进度计算 0–100 百分比。 */
    private int jobPercent(ProgressTracker tracker) {
        if (PHASE_DONE.equals(tracker.phase)) {
            return 100;
        }
        if (PHASE_SUMMARIZING.equals(tracker.phase)) {
            int total = Math.max(1, tracker.mapTotal);
            return 10 + (int) Math.round(55.0 * Math.min(1.0, tracker.mapDone / (double) total));
        }
        if (PHASE_SYNTHESIZING.equals(tracker.phase)) {
            if ("SUCCEEDED".equals(stepStatus(tracker, "lorebook"))) {
                return 88;
            }
            if ("SUCCEEDED".equals(stepStatus(tracker, "card"))) {
                return 75;
            }
            return 68;
        }
        if (PHASE_REVIEWING.equals(tracker.phase)) {
            return 92;
        }
        if (PHASE_FAILED.equals(tracker.phase)) {
            return tracker.lastPercent;
        }
        return 5;
    }

    /** 读取步骤状态。 */
    private String stepStatus(ProgressTracker tracker, String key) {
        for (var step : tracker.steps) {
            if (step.key().equals(key)) {
                return step.status();
            }
        }
        return "";
    }

    /** 当前进度步骤文案（用于通用任务面板）。 */
    private String currentStepText(ProgressTracker tracker) {
        if (PHASE_FAILED.equals(tracker.phase)) {
            return "失败：" + lastFailedStepDetail(tracker);
        }
        if (PHASE_DONE.equals(tracker.phase)) {
            return "完成";
        }
        RoleplayWorkspaceProgress.StepProgress running = null;
        for (var step : tracker.steps) {
            if ("RUNNING".equals(step.status())) {
                running = step;
                break;
            }
        }
        if (running != null) {
            String detail = StringUtils.hasText(running.detail()) ? " · " + running.detail() : "";
            return RoleplayWorkspaceTextUtils.truncate(running.label() + detail, 180);
        }
        return tracker.chaptersDone + "/" + tracker.chaptersTotal + " 章 · "
                + tracker.mapDone + "/" + tracker.mapTotal + " 块";
    }

    /** 失败步骤摘要。 */
    private String lastFailedStepDetail(ProgressTracker tracker) {
        for (var step : tracker.steps) {
            if ("FAILED".equals(step.status()) && StringUtils.hasText(step.detail())) {
                return RoleplayWorkspaceTextUtils.truncate(step.detail(), 160);
            }
        }
        return "生成失败";
    }

    /** 在异常链中查找模型输出异常（CompletableFuture/ExecutionException 会包一层）。 */
    private RoleplayWorkspaceModelOutputException findOutputException(Throwable throwable) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth++ < 8) {
            if (current instanceof RoleplayWorkspaceModelOutputException outputException) {
                return outputException;
            }
            current = current.getCause();
        }
        return null;
    }

    /** runMap 中用于刷新进度：tracker 持有 row 引用。 */
    private RoleplayWorkspaceImport organizerRow(ProgressTracker tracker) {
        return tracker.importRow;
    }

    private double coveragePercent(RoleplayWorkspaceTextService.SamplingResult sampling) {
        return sampling.totalChars() == 0 ? 0
                : Math.round(sampling.sampledChars() * 10000.0 / sampling.totalChars()) / 100.0;
    }

    private String mapNodeKey(RoleplayWorkspaceTextService.Chunk chunk) {
        String key = "map:" + chunk.arcId() + ":" + chunk.chapterId() + ":" + chunk.chunkIndex();
        if (key.length() <= 150) {
            return key;
        }
        return key.substring(0, 110) + ":" + hash(key).substring(0, 32);
    }

    private String mapInputHash(RoleplayWorkspaceTextService.Chunk chunk) {
        return hash(RoleplayWorkspaceMapService.PROMPT_VERSION + "|" + chunk.chapterId() + "|"
                + chunk.chunkIndex() + "|" + chunk.text());
    }

    private String hash(String text) {
        return RoleplayWorkspaceTextUtils.sha256(text == null ? "" : text);
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            throw new IllegalStateException("JSON 序列化失败", exception);
        }
    }

    private <T> T readJson(String json, Class<T> type) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception exception) {
            return null;
        }
    }

    /** 进度跟踪器。 */
    private static final class ProgressTracker {
        private String phase = PHASE_STRUCTURING;
        private final List<RoleplayWorkspaceProgress.StepProgress> steps = new ArrayList<>(List.of(
                new RoleplayWorkspaceProgress.StepProgress("structure", "解析资料", "PENDING", ""),
                new RoleplayWorkspaceProgress.StepProgress("map", "章节局部理解", "PENDING", ""),
                new RoleplayWorkspaceProgress.StepProgress("card", "生成角色卡", "PENDING", ""),
                new RoleplayWorkspaceProgress.StepProgress("lorebook", "生成世界书", "PENDING", ""),
                new RoleplayWorkspaceProgress.StepProgress("review", "独立校验", "PENDING", "")));
        private int chaptersTotal;
        private int chaptersDone;
        private int mapTotal;
        private int mapDone;
        private String coverageNote = "";
        private List<String> failedChapters = List.of();
        private final List<String> warnings = new ArrayList<>();
        private RoleplayWorkspaceImport importRow;
        private String jobId;
        private boolean forcePublish = true;
        private long lastPublishAt;
        private int lastPercent;

        void setStep(String key, String status, String detail) {
            for (int i = 0; i < steps.size(); i++) {
                RoleplayWorkspaceProgress.StepProgress s = steps.get(i);
                if (s.key().equals(key)) {
                    steps.set(i, new RoleplayWorkspaceProgress.StepProgress(key, s.label(), status, detail));
                    forcePublish = true;
                    return;
                }
            }
        }

        void failRunningStep(String error) {
            for (int i = 0; i < steps.size(); i++) {
                RoleplayWorkspaceProgress.StepProgress s = steps.get(i);
                if ("RUNNING".equals(s.status())) {
                    steps.set(i, new RoleplayWorkspaceProgress.StepProgress(s.key(), s.label(), "FAILED", error));
                    return;
                }
            }
        }

        RoleplayWorkspaceProgress toProgress() {
            return new RoleplayWorkspaceProgress(phase, new ArrayList<>(steps), chaptersTotal,
                    chaptersDone, mapTotal, mapDone, coverageNote, new ArrayList<>(failedChapters),
                    new ArrayList<>(new LinkedHashSet<>(warnings)));
        }
    }

    private record ChunkOutcome(RoleplayWorkspaceTextService.Chunk chunk,
                                RoleplayWorkspaceMapPayload payload, String error) {
    }

    private record MapResult(Map<String, RoleplayWorkspaceMapPayload> mapResults,
                             Set<String> failedChunkKeys, List<String> failedChapters,
                             int successChapters) {
    }
}
