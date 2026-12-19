package com.mychat.service.knowledge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.entity.po.DocumentMeta;
import com.mychat.entity.po.KnowledgeBase;
import com.mychat.entity.po.KnowledgeBaseSettings;
import com.mychat.mapper.DocumentMetaMapper;
import com.mychat.mapper.KnowledgeBaseMapper;
import com.mychat.service.knowledge.api.KbScope;
import com.mychat.service.knowledge.api.QueryRewriteMode;
import com.mychat.service.knowledge.api.RagContext;
import com.mychat.service.knowledge.api.RetrievalHit;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.api.RetrieveTestCommand;
import com.mychat.service.knowledge.api.RetrieveTestResponse;
import com.mychat.service.knowledge.api.spi.RetrievalPipeline;
import com.mychat.service.knowledge.impl.DefaultRetrievalPipeline;
import com.mychat.service.knowledge.impl.NoopReranker;
import com.mychat.service.knowledge.impl.RagContextRenderer;
import com.mychat.service.knowledge.impl.VectorCandidateRetriever;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;

/**
 * 知识库检索：召回测试、问答上下文拼装（kbScope 目录/向量），以及聊天引用装配。
 */
@Slf4j
@Service
public class KnowledgeRetrievalService {

    /** 模拟问题字数上限，避免超长 embedding。 */
    public static final int MAX_QUERY_CHARS = 1000;

    /** 兼容常量：引用摘录上限与渲染器一致。 */
    public static final int CITATION_SNIPPET_MAX_CHARS = RagContextRenderer.CITATION_SNIPPET_MAX_CHARS;

    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final DocumentMetaMapper documentMetaMapper;
    private final RetrievalPipeline retrievalPipeline;
    private final RagContextRenderer renderer;

    /** 生产装配：注入检索流水线与上下文渲染器。 */
    @Autowired
    public KnowledgeRetrievalService(
            KnowledgeBaseMapper knowledgeBaseMapper,
            DocumentMetaMapper documentMetaMapper,
            RetrievalPipeline retrievalPipeline,
            RagContextRenderer renderer) {
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.documentMetaMapper = documentMetaMapper;
        this.retrievalPipeline = retrievalPipeline;
        this.renderer = renderer;
    }

    /** 测试/兼容构造：按默认向量流水线与默认渲染器组装。 */
    public KnowledgeRetrievalService(
            KnowledgeBaseMapper knowledgeBaseMapper,
            DocumentMetaMapper documentMetaMapper,
            VectorStore vectorStore) {
        this(knowledgeBaseMapper, documentMetaMapper,
                new DefaultRetrievalPipeline(new VectorCandidateRetriever(vectorStore), new NoopReranker()),
                new RagContextRenderer());
    }

    /**
     * 按 kbId 过滤检索；topK / 阈值未传则用该库已存值，不写库。
     */
    public RetrieveTestResponse retrieveTest(RetrieveTestCommand request) {
        // 解析参数：库必须存在；query 非空；检索项缺省用库设置
        if (request == null || !StringUtils.hasText(request.getKbId())) {
            throw new IllegalArgumentException("必须绑定知识库");
        }
        String kbId = request.getKbId().trim();
        KnowledgeBase kb = knowledgeBaseMapper.selectById(kbId);
        if (kb == null) {
            throw new IllegalArgumentException("知识库不存在");
        }
        if (!StringUtils.hasText(request.getQuery())) {
            throw new IllegalArgumentException("query 不能为空");
        }
        String query = request.getQuery().trim();
        if (query.isEmpty()) {
            throw new IllegalArgumentException("query 不能为空");
        }
        if (query.length() > MAX_QUERY_CHARS) {
            throw new IllegalArgumentException("query 不能超过 " + MAX_QUERY_CHARS + " 字");
        }
        int topK = request.getTopK() != null
                ? request.getTopK()
                : KnowledgeBaseSettings.topKOrDefault(kb.getTopK());
        double threshold = request.getSimilarityThreshold() != null
                ? request.getSimilarityThreshold()
                : KnowledgeBaseSettings.thresholdOrDefault(kb.getSimilarityThreshold());
        KnowledgeBaseSettings.validate(
                KnowledgeBaseSettings.DEFAULT_CHUNK_SIZE,
                KnowledgeBaseSettings.DEFAULT_CHUNK_OVERLAP,
                topK,
                threshold);
        QueryRewriteMode mode = resolveMode(request.getQueryMode(), kb);
        int queryCount = resolveQueryCount(request.getMultiQueryCount(), kb);
        KnowledgeBaseSettings.validateQueryOptions(mode.wireValue(), queryCount);
        ResolvedHybrid hybrid = resolveHybridOptions(
                request.getHybridEnabled(), request.getHybridFusion(), request.getHybridVectorWeight(),
                request.getHybridKeywordWeight(), request.getHybridRrfK(), request.getHybridVectorTopK(),
                request.getHybridKeywordTopK(), request.getHybridKeywordMinMatch(), kb);
        ResolvedRerank rerank = resolveRerankOptions(
                request.getRerankEnabled(), request.getRerankCandidateTopK(),
                request.getRerankScoreThreshold(), kb);

        // 召回测试仍走向量，便于对照分数
        RetrievalRequest retrievalRequest = new RetrievalRequest();
        retrievalRequest.setKbId(kbId);
        retrievalRequest.setQuery(query);
        retrievalRequest.setTopK(topK);
        retrievalRequest.setSimilarityThreshold(threshold);
        retrievalRequest.setScope(KbScope.VECTOR);
        retrievalRequest.setQueryMode(mode.wireValue());
        retrievalRequest.setMultiQueryCount(queryCount);
        applyHybrid(retrievalRequest, hybrid);
        applyRerank(retrievalRequest, rerank);
        RetrievalResult result = retrievalPipeline.retrieve(retrievalRequest);
        List<RetrievalHit> hits = result.getHits() != null ? result.getHits() : List.of();
        log.info("召回测试 kbId={} topK={} threshold={} mode={} count={} queries={} hybrid={} channels={} rewriteFallback={} keywordFallback={} hits={}",
                kbId, topK, threshold, mode.wireValue(), queryCount,
                result.getEffectiveQueries() == null ? 0 : result.getEffectiveQueries().size(),
                hybrid.enabled(), result.getRetrievalChannels(), result.isRewriteFallback(),
                result.isKeywordFallback(), hits.size());

        // 组装响应：回显实际使用的 topK/阈值/查询优化参数与有效查询
        RetrieveTestResponse response = new RetrieveTestResponse();
        response.setKbId(kbId);
        response.setTopK(topK);
        response.setSimilarityThreshold(threshold);
        response.setHits(new ArrayList<>(hits));
        response.setQueryMode(result.getQueryMode() != null ? result.getQueryMode() : mode.wireValue());
        response.setMultiQueryCount(result.getMultiQueryCount() > 0 ? result.getMultiQueryCount() : queryCount);
        response.setEffectiveQueries(result.getEffectiveQueries() != null
                ? new ArrayList<>(result.getEffectiveQueries()) : new ArrayList<>(List.of(query)));
        response.setRewriteFallback(result.isRewriteFallback());
        applyHybridResponse(response, hybrid);
        applyRerankResponse(response, rerank, result);
        response.setKeywordFallback(result.isKeywordFallback());
        response.setRetrievalChannels(result.getRetrievalChannels() == null
                || result.getRetrievalChannels().isEmpty()
                ? (hybrid.enabled() ? List.of("vector", "keyword") : List.of("vector"))
                : new ArrayList<>(result.getRetrievalChannels()));
        return response;
    }

    /**
     * 结构化检索：校验知识库、查询与参数后走检索流水线，供评估与扩展调用。
     */
    public RetrievalResult retrieve(RetrievalRequest request) {
        // 校验必填项：知识库必须存在，query 长度不能超过 embedding 上限
        if (request == null || !StringUtils.hasText(request.getKbId())) {
            throw new IllegalArgumentException("必须绑定知识库");
        }
        String kbId = request.getKbId().trim();
        KnowledgeBase kb = knowledgeBaseMapper.selectById(kbId);
        if (kb == null) {
            throw new IllegalArgumentException("知识库不存在");
        }
        if (!StringUtils.hasText(request.getQuery())) {
            throw new IllegalArgumentException("query 不能为空");
        }
        String query = request.getQuery().trim();
        if (query.length() > MAX_QUERY_CHARS) {
            throw new IllegalArgumentException("query 不能超过 " + MAX_QUERY_CHARS + " 字");
        }
        int topK = request.getTopK() != null
                ? request.getTopK()
                : KnowledgeBaseSettings.topKOrDefault(kb.getTopK());
        double threshold = request.getSimilarityThreshold() != null
                ? request.getSimilarityThreshold()
                : KnowledgeBaseSettings.thresholdOrDefault(kb.getSimilarityThreshold());
        KnowledgeBaseSettings.validate(
                KnowledgeBaseSettings.DEFAULT_CHUNK_SIZE,
                KnowledgeBaseSettings.DEFAULT_CHUNK_OVERLAP,
                topK,
                threshold);
        QueryRewriteMode mode = resolveMode(request.getQueryMode(), kb);
        int queryCount = resolveQueryCount(request.getMultiQueryCount(), kb);
        KnowledgeBaseSettings.validateQueryOptions(mode.wireValue(), queryCount);
        ResolvedHybrid hybrid = resolveHybridOptions(
                request.getHybridEnabled(), request.getHybridFusion(), request.getHybridVectorWeight(),
                request.getHybridKeywordWeight(), request.getHybridRrfK(), request.getHybridVectorTopK(),
                request.getHybridKeywordTopK(), request.getHybridKeywordMinMatch(), kb);
        ResolvedRerank rerank = resolveRerankOptions(
                request.getRerankEnabled(), request.getRerankCandidateTopK(),
                request.getRerankScoreThreshold(), kb);
        // 解析缺省参数后交给可替换检索流水线
        RetrievalRequest normalized = new RetrievalRequest();
        normalized.setKbId(kbId);
        normalized.setQuery(query);
        normalized.setTopK(topK);
        normalized.setSimilarityThreshold(threshold);
        normalized.setScope(request.getScope() != null ? request.getScope() : KbScope.VECTOR);
        normalized.setMetadataFilters(request.getMetadataFilters());
        normalized.setStrategyId(StringUtils.hasText(request.getStrategyId())
                ? request.getStrategyId()
                : RetrievalRequest.DEFAULT_STRATEGY);
        normalized.setQueryMode(mode.wireValue());
        normalized.setMultiQueryCount(queryCount);
        applyHybrid(normalized, hybrid);
        applyRerank(normalized, rerank);
        RetrievalResult result = retrievalPipeline.retrieve(normalized);
        // 回填知识库与命中数，保证结果自描述
        result.setKbId(kbId);
        if (result.getHits() == null) {
            result.setHits(new ArrayList<>());
        }
        result.setChunkHits(result.getHits().size());
        if (!StringUtils.hasText(result.getQueryMode())) {
            result.setQueryMode(mode.wireValue());
        }
        if (result.getMultiQueryCount() <= 0) {
            result.setMultiQueryCount(queryCount);
        }
        if (result.getEffectiveQueries() == null || result.getEffectiveQueries().isEmpty()) {
            result.setEffectiveQueries(new ArrayList<>(List.of(query)));
        }
        applyHybridResult(result, hybrid);
        applyRerankResult(result, rerank);
        return result;
    }

    /** 为 RAG 生成拼装好的上下文。双参默认向量检索（Routing / Demo）。 */
    public RagContext buildRagContext(String kbId, String query) {
        return buildRagContext(kbId, query, KbScope.VECTOR);
    }

    /**
     * 按编排器给出的范围约束装配上下文。
     * CATALOG: 只拼目录；VECTOR: 检索，0 hit 仍可回退目录。
     */
    public RagContext buildRagContext(String kbId, String query, KbScope scope) {
        // 参数归一化：空知识库直接返回空上下文
        if (!StringUtils.hasText(kbId)) {
            return RagContext.empty("【检索上下文为空】未绑定知识库。");
        }
        String id = kbId.trim();
        String q = query == null ? "" : query.trim();
        KnowledgeBase kb = knowledgeBaseMapper.selectById(id);
        List<DocumentMeta> readyDocs = listReadyDocs(id);
        KbScope resolved = scope != null ? scope : KbScope.VECTOR;
        if (resolved == KbScope.CATALOG) {
            log.info("kbScope=catalog 走文档目录 kbId={} docs={}", id, readyDocs.size());
            return renderer.catalogContext(kb, readyDocs, true);
        }
        // 向量检索：按库配置或默认值取 topK / 阈值
        int topK = KnowledgeBaseSettings.topKOrDefault(kb != null ? kb.getTopK() : null);
        double threshold = KnowledgeBaseSettings.thresholdOrDefault(kb != null ? kb.getSimilarityThreshold() : null);
        QueryRewriteMode mode = resolveMode(null, kb);
        int queryCount = resolveQueryCount(null, kb);
        KnowledgeBaseSettings.validateQueryOptions(mode.wireValue(), queryCount);
        ResolvedHybrid hybrid = resolveHybridOptions(null, null, null, null, null, null, null, null, kb);
        ResolvedRerank rerank = resolveRerankOptions(null, null, null, kb);
        List<RetrievalHit> hits = List.of();
        if (StringUtils.hasText(q)) {
            RetrievalRequest request = new RetrievalRequest();
            request.setKbId(id);
            request.setQuery(q);
            request.setTopK(topK);
            request.setSimilarityThreshold(threshold);
            request.setScope(KbScope.VECTOR);
            request.setQueryMode(mode.wireValue());
            request.setMultiQueryCount(queryCount);
            applyHybrid(request, hybrid);
            applyRerank(request, rerank);
            RetrievalResult result = retrievalPipeline.retrieve(request);
            hits = result.getHits() == null ? List.of() : result.getHits();
            log.info("检索 kbId={} mode={} count={} queries={} hybrid={} channels={} rewriteFallback={} keywordFallback={} hits={}",
                    id, result.getQueryMode(), result.getMultiQueryCount(),
                    result.getEffectiveQueries() == null ? 0 : result.getEffectiveQueries().size(),
                    hybrid.enabled(), result.getRetrievalChannels(), result.isRewriteFallback(),
                    result.isKeywordFallback(), hits.size());
        }
        // 向量 0 hit 时按既有策略回退到文档目录
        if (hits.isEmpty()) {
            if (!readyDocs.isEmpty()) {
                log.info("向量 0 hit，改用文档目录 kbId={}", id);
                return renderer.catalogContext(kb, readyDocs, false);
            }
            return RagContext.empty("【检索上下文为空】该知识库尚无已就绪文档。");
        }
        return renderer.chunkContext(hits);
    }

    /** 把用户问题与检索上下文拼成正式提示词。 */
    public static String wrapUserWithContext(String userText, String ragContext) {
        String question = userText != null ? userText : "";
        String ctx = StringUtils.hasText(ragContext) ? ragContext : "（无）";
        return question + "\n\n【检索上下文】\n" + ctx;
    }

    /**
     * 列出该库已就绪文档，供目录兜底。
     */
    List<DocumentMeta> listReadyDocs(String kbId) {
        LambdaQueryWrapper<DocumentMeta> q = new LambdaQueryWrapper<>();
        q.eq(DocumentMeta::getKbId, kbId)
                .eq(DocumentMeta::getStatus, DocumentMeta.STATUS_READY)
                .orderByAsc(DocumentMeta::getCreatedAt);
        List<DocumentMeta> docs = documentMetaMapper.selectList(q);
        return docs != null ? docs : List.of();
    }

    /** 解析单次覆盖或知识库默认查询模式。 */
    private QueryRewriteMode resolveMode(String override, KnowledgeBase kb) {
        String raw = StringUtils.hasText(override)
                ? override
                : KnowledgeBaseSettings.queryModeOrDefault(kb != null ? kb.getQueryMode() : null);
        QueryRewriteMode mode = QueryRewriteMode.fromNullable(raw);
        return mode == null ? QueryRewriteMode.OFF : mode;
    }

    /** 解析单次覆盖或知识库默认 Multi-Query 变体数。 */
    private int resolveQueryCount(Integer override, KnowledgeBase kb) {
        if (override != null) {
            return override;
        }
        return KnowledgeBaseSettings.multiQueryCountOrDefault(kb != null ? kb.getMultiQueryCount() : null);
    }

    /** 解析混合检索配置：单次覆盖优先，否则取知识库默认并统一校验。 */
    private ResolvedHybrid resolveHybridOptions(Boolean enabledOverride, String fusionOverride,
                                                Double vectorWeightOverride, Double keywordWeightOverride,
                                                Integer rrfKOverride, Integer vectorTopKOverride,
                                                Integer keywordTopKOverride, Double keywordMinMatchOverride,
                                                KnowledgeBase kb) {
        boolean enabled = enabledOverride != null
                ? enabledOverride
                : KnowledgeBaseSettings.hybridEnabledOrDefault(kb != null ? kb.getHybridEnabled() : null);
        String fusionRaw = StringUtils.hasText(fusionOverride)
                ? fusionOverride
                : (kb != null ? kb.getHybridFusion() : null);
        String fusion = KnowledgeBaseSettings.normalizeHybridFusion(fusionRaw);
        double vectorWeight = vectorWeightOverride != null
                ? vectorWeightOverride
                : KnowledgeBaseSettings.hybridVectorWeightOrDefault(
                        kb != null ? kb.getHybridVectorWeight() : null);
        double keywordWeight = keywordWeightOverride != null
                ? keywordWeightOverride
                : KnowledgeBaseSettings.hybridKeywordWeightOrDefault(
                        kb != null ? kb.getHybridKeywordWeight() : null);
        int rrfK = rrfKOverride != null
                ? rrfKOverride
                : KnowledgeBaseSettings.hybridRrfKOrDefault(kb != null ? kb.getHybridRrfK() : null);
        int vectorTopK = vectorTopKOverride != null
                ? vectorTopKOverride
                : KnowledgeBaseSettings.hybridVectorTopKOrDefault(
                        kb != null ? kb.getHybridVectorTopK() : null);
        int keywordTopK = keywordTopKOverride != null
                ? keywordTopKOverride
                : KnowledgeBaseSettings.hybridKeywordTopKOrDefault(
                        kb != null ? kb.getHybridKeywordTopK() : null);
        double keywordMinMatch = keywordMinMatchOverride != null
                ? keywordMinMatchOverride
                : KnowledgeBaseSettings.hybridKeywordMinMatchOrDefault(
                        kb != null ? kb.getHybridKeywordMinMatch() : null);
        fusion = KnowledgeBaseSettings.validateHybridOptions(
                fusion, vectorWeight, keywordWeight, rrfK, vectorTopK, keywordTopK, keywordMinMatch);
        return new ResolvedHybrid(enabled, fusion, vectorWeight, keywordWeight,
                rrfK, vectorTopK, keywordTopK, keywordMinMatch);
    }

    /** 把解析后的混合配置写入检索请求。 */
    private static void applyHybrid(RetrievalRequest request, ResolvedHybrid hybrid) {
        request.setHybridEnabled(hybrid.enabled());
        request.setHybridFusion(hybrid.fusion());
        request.setHybridVectorWeight(hybrid.vectorWeight());
        request.setHybridKeywordWeight(hybrid.keywordWeight());
        request.setHybridRrfK(hybrid.rrfK());
        request.setHybridVectorTopK(hybrid.vectorTopK());
        request.setHybridKeywordTopK(hybrid.keywordTopK());
        request.setHybridKeywordMinMatch(hybrid.keywordMinMatch());
    }

    /** 把解析后的混合配置回填召回测试响应。 */
    private static void applyHybridResponse(RetrieveTestResponse response, ResolvedHybrid hybrid) {
        response.setHybridEnabled(hybrid.enabled());
        response.setHybridFusion(hybrid.fusion());
        response.setHybridVectorWeight(hybrid.vectorWeight());
        response.setHybridKeywordWeight(hybrid.keywordWeight());
        response.setHybridRrfK(hybrid.rrfK());
        response.setHybridVectorTopK(hybrid.vectorTopK());
        response.setHybridKeywordTopK(hybrid.keywordTopK());
        response.setHybridKeywordMinMatch(hybrid.keywordMinMatch());
    }

    /** 回填检索结果中缺失的混合配置与通道信息，保证结果自描述。 */
    private static void applyHybridResult(RetrievalResult result, ResolvedHybrid hybrid) {
        result.setHybridEnabled(hybrid.enabled());
        result.setHybridFusion(hybrid.fusion());
        result.setHybridVectorWeight(hybrid.vectorWeight());
        result.setHybridKeywordWeight(hybrid.keywordWeight());
        result.setHybridRrfK(hybrid.rrfK());
        result.setHybridVectorTopK(hybrid.vectorTopK());
        result.setHybridKeywordTopK(hybrid.keywordTopK());
        result.setHybridKeywordMinMatch(hybrid.keywordMinMatch());
        if (result.getRetrievalChannels() == null || result.getRetrievalChannels().isEmpty()) {
            result.setRetrievalChannels(hybrid.enabled() && !result.isKeywordFallback()
                    ? List.of("vector", "keyword") : List.of("vector"));
        }
    }

    /** 解析精排配置：单次覆盖优先，否则取知识库默认并统一校验。 */
    private ResolvedRerank resolveRerankOptions(Boolean enabledOverride, Integer candidateTopKOverride,
                                                Double scoreThresholdOverride, KnowledgeBase kb) {
        boolean enabled = enabledOverride != null
                ? enabledOverride
                : KnowledgeBaseSettings.rerankEnabledOrDefault(kb != null ? kb.getRerankEnabled() : null);
        int candidateTopK = candidateTopKOverride != null
                ? candidateTopKOverride
                : KnowledgeBaseSettings.rerankCandidateTopKOrDefault(
                        kb != null ? kb.getRerankCandidateTopK() : null);
        double scoreThreshold = scoreThresholdOverride != null
                ? scoreThresholdOverride
                : KnowledgeBaseSettings.rerankScoreThresholdOrDefault(
                        kb != null ? kb.getRerankScoreThreshold() : null);
        KnowledgeBaseSettings.validateRerankOptions(candidateTopK, scoreThreshold);
        return new ResolvedRerank(enabled, candidateTopK, scoreThreshold);
    }

    /** 把解析后的精排配置写入检索请求。 */
    private static void applyRerank(RetrievalRequest request, ResolvedRerank rerank) {
        request.setRerankEnabled(rerank.enabled());
        request.setRerankCandidateTopK(rerank.candidateTopK());
        request.setRerankScoreThreshold(rerank.scoreThreshold());
    }

    /** 把精排配置、模型与回退标记回填召回测试响应。 */
    private static void applyRerankResponse(RetrieveTestResponse response, ResolvedRerank rerank,
                                            RetrievalResult result) {
        response.setRerankEnabled(rerank.enabled());
        response.setRerankCandidateTopK(rerank.candidateTopK());
        response.setRerankScoreThreshold(rerank.scoreThreshold());
        response.setRerankModel(result.getRerankModel());
        response.setRerankFallback(result.isRerankFallback());
    }

    /** 回填检索结果精排配置（失败回退与模型来自流水线）。 */
    private static void applyRerankResult(RetrievalResult result, ResolvedRerank rerank) {
        result.setRerankEnabled(rerank.enabled());
        result.setRerankCandidateTopK(rerank.candidateTopK());
        result.setRerankScoreThreshold(rerank.scoreThreshold());
    }

    /** 已解析并校验的混合检索配置。 */
    private record ResolvedHybrid(boolean enabled, String fusion, double vectorWeight,
                                  double keywordWeight, int rrfK, int vectorTopK,
                                  int keywordTopK, double keywordMinMatch) {
    }

    /** 已解析并校验的精排配置。 */
    private record ResolvedRerank(boolean enabled, int candidateTopK, double scoreThreshold) {
    }
}
