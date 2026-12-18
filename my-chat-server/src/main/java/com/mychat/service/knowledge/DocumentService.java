package com.mychat.service.knowledge;

import com.mychat.entity.po.KnowledgeBaseSettings;
import com.mychat.service.document.DocumentTextExtractor;
import com.mychat.service.knowledge.api.KnowledgeMetadataKeys;
import com.mychat.service.knowledge.api.spi.ChunkDraft;
import com.mychat.service.knowledge.api.spi.ChunkingOptions;
import com.mychat.service.knowledge.api.spi.ChunkingStrategy;
import com.mychat.service.knowledge.impl.DefaultChunkingStrategy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 解析上传文件并按知识库切分参数切成向量段。
 */
@Slf4j
@Service
public class DocumentService {

    private final DocumentTextExtractor textExtractor;
    private final ChunkingStrategy chunkingStrategy;

    /** 测试与兼容用无参构造：使用默认解析器与默认切分策略。 */
    public DocumentService() {
        this(new DocumentTextExtractor(), new DefaultChunkingStrategy());
    }

    /** 生产装配：注入共享解析器与可替换切分策略。 */
    @Autowired
    public DocumentService(DocumentTextExtractor textExtractor, ChunkingStrategy chunkingStrategy) {
        this.textExtractor = textExtractor;
        this.chunkingStrategy = chunkingStrategy;
    }

    public ProcessedDocument processDocument(InputStream inputStream, String filename, String kbId) {
        return processDocument(inputStream, filename, kbId, UUID.randomUUID().toString());
    }

    /**
     * 按已有文档 ID 切段，切分参数用平台默认（800 / 0）。
     */
    public ProcessedDocument processDocument(InputStream inputStream, String filename, String kbId, String documentId) {
        return processDocument(
                inputStream, filename, kbId, documentId,
                KnowledgeBaseSettings.DEFAULT_CHUNK_SIZE,
                KnowledgeBaseSettings.DEFAULT_CHUNK_OVERLAP);
    }

    /**
     * 按已有文档 ID 与指定切分参数切段（异步入库必须用先插入的 document_meta.id）。
     */
    public ProcessedDocument processDocument(
            InputStream inputStream,
            String filename,
            String kbId,
            String documentId,
            int chunkSize,
            int chunkOverlap) {
        if (!StringUtils.hasText(documentId)) {
            throw new IllegalArgumentException("documentId 不能为空");
        }
        log.info("Processing document: {}, kbId={}, documentId={}, chunkSize={}, overlap={}",
                filename, kbId, documentId, chunkSize, chunkOverlap);
        try {
            String content = textExtractor.extractPlainText(inputStream, filename);
            if (content == null || content.isBlank()) {
                throw new RuntimeException("空文件非法！");
            }
            // 构造基础 metadata：文件名、文档 ID、知识库 ID，与既有向量 metadata 约定一致
            Map<String, Object> metadata = new HashMap<>();
            metadata.put(KnowledgeMetadataKeys.FILENAME, filename);
            metadata.put(KnowledgeMetadataKeys.DOCUMENT_ID, documentId);
            if (kbId != null && !kbId.isEmpty()) {
                metadata.put(KnowledgeMetadataKeys.KB_ID, kbId);
            }
            // 切分委托给可替换策略，再按固定下标生成稳定段 ID
            List<ChunkDraft> drafts = chunkingStrategy.split(
                    documentId, content, new ChunkingOptions(chunkSize, chunkOverlap));
            List<Document> segments = new ArrayList<>(drafts.size());
            for (int i = 0; i < drafts.size(); i++) {
                ChunkDraft draft = drafts.get(i);
                Map<String, Object> segmentMeta = new HashMap<>(metadata);
                if (draft.extraMetadata() != null) {
                    segmentMeta.putAll(draft.extraMetadata());
                }
                String segmentId = UUID.nameUUIDFromBytes(
                        (documentId + "_" + i).getBytes(StandardCharsets.UTF_8)).toString();
                segments.add(new Document(segmentId, draft.text(), segmentMeta));
            }
            log.info("Document '{}' processed into {} segments", filename, segments.size());
            return new ProcessedDocument(documentId, filename, segments);
        } catch (RuntimeException e) {
            log.error("Failed to process document: {}", filename, e);
            throw e;
        } catch (Exception e) {
            log.error("Failed to process document: {}", filename, e);
            throw new RuntimeException("Document processing failed: " + e.getMessage(), e);
        }
    }

    /**
     * 聊天附件抽纯文本（不切段、不入向量库）。复用共享解析路径。
     *
     * @param inputStream 文件流（由调用方关闭 MultipartFile 生命周期）
     * @param filename    原文件名（用于按扩展名选择解析器）
     * @return 纯文本；空文件返回空串
     */
    public String extractPlainText(InputStream inputStream, String filename) throws Exception {
        return textExtractor.extractPlainText(inputStream, filename);
    }

    public record ProcessedDocument(String documentId, String filename, List<Document> segments) {}
}
