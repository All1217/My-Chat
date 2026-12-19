package com.mychat.service.knowledge.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.mychat.entity.po.DocumentMeta;
import com.mychat.entity.po.KnowledgeBase;
import com.mychat.entity.po.KnowledgeBaseSettings;
import com.mychat.mapper.DocumentMetaMapper;
import com.mychat.service.knowledge.DocumentChunkService;
import com.mychat.service.knowledge.DocumentIngestService;
import com.mychat.service.knowledge.KnowledgeBaseService;
import com.mychat.service.knowledge.KnowledgeRetrievalService;
import com.mychat.service.knowledge.api.DocumentChunkListView;
import com.mychat.service.knowledge.api.DocumentView;
import com.mychat.service.knowledge.api.KbScope;
import com.mychat.service.knowledge.api.KnowledgeBaseView;
import com.mychat.service.knowledge.api.KnowledgeFacade;
import com.mychat.service.knowledge.api.RagContext;
import com.mychat.service.knowledge.api.RetrievalRequest;
import com.mychat.service.knowledge.api.RetrievalResult;
import com.mychat.service.knowledge.api.RetrieveTestCommand;
import com.mychat.service.knowledge.api.RetrieveTestResponse;
import com.mychat.service.knowledge.api.UpdateKnowledgeBaseCommand;
import lombok.AllArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 知识库公开门面实现：对外提供视图与契约，内部仍委托既有服务与 Mapper。
 */
@Slf4j
@Service
@AllArgsConstructor
public class KnowledgeFacadeImpl implements KnowledgeFacade {

    private final KnowledgeBaseService knowledgeBaseService;
    private final DocumentMetaMapper documentMetaMapper;
    private final DocumentIngestService documentIngestService;
    private final DocumentChunkService documentChunkService;
    private final KnowledgeRetrievalService knowledgeRetrievalService;

    /** 列出全部知识库并映射为公开视图。 */
    @Override
    public List<KnowledgeBaseView> listKnowledgeBases() {
        List<KnowledgeBase> rows = knowledgeBaseService.list();
        List<KnowledgeBaseView> out = new ArrayList<>();
        if (rows != null) {
            for (KnowledgeBase row : rows) {
                out.add(toKnowledgeBaseView(row));
            }
        }
        return out;
    }

    /** 创建知识库：补齐默认值、校验参数后保存，与原有 Controller 行为一致。 */
    @Override
    public KnowledgeBaseView createKnowledgeBase(String name, String description) {
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId(UUID.randomUUID().toString());
        kb.setName(name);
        kb.setDescription(description);
        KnowledgeBaseSettings.applyDefaults(kb);
        KnowledgeBaseSettings.validate(kb);
        knowledgeBaseService.save(kb);
        log.info("Created knowledge base: {} ({})", kb.getId(), kb.getName());
        return toKnowledgeBaseView(kb);
    }

    /** 更新知识库并返回最新视图。 */
    @Override
    public KnowledgeBaseView updateKnowledgeBase(UpdateKnowledgeBaseCommand command) {
        return toKnowledgeBaseView(knowledgeBaseService.updateKb(command));
    }

    /** 删除知识库及其关联数据。 */
    @Override
    public void deleteKnowledgeBase(String id) {
        knowledgeBaseService.deleteKb(id);
    }

    /** 按知识库列出文档，保持按创建时间降序的既有排序。 */
    @Override
    public List<DocumentView> listDocuments(String kbId) {
        List<DocumentMeta> rows = documentMetaMapper.selectList(
                new LambdaQueryWrapper<DocumentMeta>().eq(DocumentMeta::getKbId, kbId)
                        .orderByDesc(DocumentMeta::getCreatedAt));
        List<DocumentView> out = new ArrayList<>();
        if (rows != null) {
            for (DocumentMeta row : rows) {
                out.add(toDocumentView(row));
            }
        }
        return out;
    }

    /** 批量提交文档入库并返回登记后的视图列表。 */
    @Override
    public List<DocumentView> uploadDocuments(String kbId, List<MultipartFile> files) {
        List<DocumentMeta> rows = documentIngestService.accept(kbId, files);
        List<DocumentView> out = new ArrayList<>();
        if (rows != null) {
            for (DocumentMeta row : rows) {
                out.add(toDocumentView(row));
            }
        }
        return out;
    }

    /** 提交文档级重新向量化任务。 */
    @Override
    public DocumentView submitReindex(String documentId) {
        return toDocumentView(documentIngestService.submitReindex(documentId));
    }

    /** 删除文档并清理关联向量、切段与文件。 */
    @Override
    public void deleteDocument(String documentId) {
        documentIngestService.deleteDocument(documentId);
    }

    /** 列出某文档的只读分段。 */
    @Override
    public DocumentChunkListView listDocumentChunks(String documentId) {
        return documentChunkService.listByDocumentId(documentId);
    }

    /** 召回测试：委托内部检索服务，保持原有参数校验与参数回显。 */
    @Override
    public RetrieveTestResponse retrieveForTest(RetrieveTestCommand command) {
        return knowledgeRetrievalService.retrieveTest(command);
    }

    /** 结构化检索入口。 */
    @Override
    public RetrievalResult retrieve(RetrievalRequest request) {
        return knowledgeRetrievalService.retrieve(request);
    }

    /** 组装问答检索上下文。 */
    @Override
    public RagContext buildRagContext(String kbId, String query, KbScope scope) {
        return knowledgeRetrievalService.buildRagContext(kbId, query, scope);
    }

    /** 在异步任务线程执行文档入库。 */
    @Override
    public void ingestDocument(String documentId) throws Exception {
        documentIngestService.ingest(documentId);
    }

    /** 启动回收卡住的入库文档。 */
    @Override
    public int failStaleIngestDocuments() {
        return documentIngestService.failDocumentsForFailedIngestJobs();
    }

    /** 知识库实体转公开视图。 */
    private KnowledgeBaseView toKnowledgeBaseView(KnowledgeBase kb) {
        if (kb == null) {
            return null;
        }
        KnowledgeBaseView view = new KnowledgeBaseView();
        view.setId(kb.getId());
        view.setName(kb.getName());
        view.setDescription(kb.getDescription());
        view.setChunkSize(kb.getChunkSize());
        view.setChunkOverlap(kb.getChunkOverlap());
        view.setTopK(kb.getTopK());
        view.setSimilarityThreshold(kb.getSimilarityThreshold());
        view.setQueryMode(kb.getQueryMode());
        view.setMultiQueryCount(kb.getMultiQueryCount());
        view.setHybridEnabled(kb.getHybridEnabled());
        view.setHybridFusion(kb.getHybridFusion());
        view.setHybridVectorWeight(kb.getHybridVectorWeight());
        view.setHybridKeywordWeight(kb.getHybridKeywordWeight());
        view.setHybridRrfK(kb.getHybridRrfK());
        view.setHybridVectorTopK(kb.getHybridVectorTopK());
        view.setHybridKeywordTopK(kb.getHybridKeywordTopK());
        view.setHybridKeywordMinMatch(kb.getHybridKeywordMinMatch());
        view.setRerankEnabled(kb.getRerankEnabled());
        view.setRerankCandidateTopK(kb.getRerankCandidateTopK());
        view.setRerankScoreThreshold(kb.getRerankScoreThreshold());
        view.setParseMode(kb.getParseMode());
        view.setChunkStrategy(kb.getChunkStrategy());
        view.setLlmDocumentEnabled(kb.getLlmDocumentEnabled());
        view.setLlmChunkMode(kb.getLlmChunkMode());
        view.setLlmPrompt(kb.getLlmPrompt());
        view.setCreatedAt(kb.getCreatedAt());
        view.setUpdatedAt(kb.getUpdatedAt());
        return view;
    }

    /** 文档实体转公开视图，不暴露落盘路径。 */
    private DocumentView toDocumentView(DocumentMeta meta) {
        if (meta == null) {
            return null;
        }
        DocumentView view = new DocumentView();
        view.setId(meta.getId());
        view.setKbId(meta.getKbId());
        view.setFilename(meta.getFilename());
        view.setFileSize(meta.getFileSize());
        view.setFileType(meta.getFileType());
        view.setChunkCount(meta.getChunkCount());
        view.setStatus(meta.getStatus());
        view.setErrorMessage(meta.getErrorMessage());
        view.setCreatedAt(meta.getCreatedAt());
        view.setUpdatedAt(meta.getUpdatedAt());
        return view;
    }
}
