package com.mychat.service.knowledge.api;

import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 知识库模块唯一公开门面：所有外部 HTTP、Job、Agent 与聊天适配器只依赖本接口。
 */
public interface KnowledgeFacade {

    /** 列出全部知识库。 */
    List<KnowledgeBaseView> listKnowledgeBases();

    /** 创建知识库并补齐默认切分/检索参数。 */
    KnowledgeBaseView createKnowledgeBase(String name, String description);

    /** 更新知识库名称、描述与切分/检索参数。 */
    KnowledgeBaseView updateKnowledgeBase(UpdateKnowledgeBaseCommand command);

    /** 删除知识库及其文档、向量和落盘文件。 */
    void deleteKnowledgeBase(String id);

    /** 按知识库列出文档，按创建时间降序。 */
    List<DocumentView> listDocuments(String kbId);

    /** 批量提交文档入库，立即返回已登记文档。 */
    List<DocumentView> uploadDocuments(String kbId, List<MultipartFile> files);

    /** 提交文档级重新向量化任务。 */
    DocumentView submitReindex(String documentId);

    /** 删除文档并清理向量、切段和落盘文件。 */
    void deleteDocument(String documentId);

    /** 查看某文档的只读分段列表。 */
    DocumentChunkListView listDocumentChunks(String documentId);

    /** 召回测试：仅向量检索，不调用生成模型。 */
    RetrieveTestResponse retrieveForTest(RetrieveTestCommand command);

    /** 结构化检索入口，供评估与后续扩展调用。 */
    RetrievalResult retrieve(RetrievalRequest request);

    /** 为问答装配检索上下文与引用。 */
    RagContext buildRagContext(String kbId, String query, KbScope scope);

    /** 在异步任务线程执行单文档入库/重索引。 */
    void ingestDocument(String documentId) throws Exception;

    /** 启动回收：把因入库任务失败而卡在 PROCESSING 的文档标为 FAILED。 */
    int failStaleIngestDocuments();
}
