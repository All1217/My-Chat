package com.mychat.service.knowledge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mychat.config.IngestProperties;
import com.mychat.entity.po.AsyncJob;
import com.mychat.entity.po.DocumentMeta;
import com.mychat.entity.po.KnowledgeBase;
import com.mychat.entity.po.KnowledgeBaseSettings;
import com.mychat.job.AsyncJobService;
import com.mychat.mapper.AsyncJobMapper;
import com.mychat.mapper.DocumentMetaMapper;
import com.mychat.mapper.KnowledgeBaseMapper;
import com.mychat.service.knowledge.api.KnowledgeMetadataKeys;
import com.mychat.service.knowledge.api.KnowledgeJobs;
import com.mychat.document.DocumentProcessingService;
import com.mychat.document.api.DocumentProcessingRequest;
import com.mychat.document.api.DocumentSource;
import com.mychat.document.api.ProcessedChunk;
import com.mychat.document.api.ProcessedDocument;
import com.mychat.document.api.ProcessingProfile;
import org.springframework.ai.document.Document;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.InputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 知识库入库与文档级重新向量化：HTTP 只落盘/校验并提交 Job；切段与 embedding 在 {@link #ingest}。
 */
@Slf4j
@Service
public class DocumentIngestService {

    public static final String JOB_TYPE = KnowledgeJobs.KB_INGEST;

    private static final int ERROR_MAX_CHARS = 1000;

    private final IngestProperties ingestProperties;
    private final KnowledgeBaseMapper knowledgeBaseMapper;
    private final DocumentMetaMapper documentMetaMapper;
    private final AsyncJobMapper asyncJobMapper;
    private final AsyncJobService asyncJobService;
    private final EmbeddingService embeddingService;
    private final DocumentProcessingService documentProcessingService;
    private final DocumentChunkService documentChunkService;
    /** Spring Boot 4 只注册 Jackson 3 Bean，Jackson 2 Mapper 需自建（与 ChatStreamEventWriter 一致） */
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DocumentIngestService(
            IngestProperties ingestProperties,
            KnowledgeBaseMapper knowledgeBaseMapper,
            DocumentMetaMapper documentMetaMapper,
            AsyncJobMapper asyncJobMapper,
            @Lazy AsyncJobService asyncJobService,
            DocumentProcessingService documentProcessingService,
            EmbeddingService embeddingService,
            DocumentChunkService documentChunkService) {
        this.ingestProperties = ingestProperties;
        this.knowledgeBaseMapper = knowledgeBaseMapper;
        this.documentMetaMapper = documentMetaMapper;
        this.asyncJobMapper = asyncJobMapper;
        this.asyncJobService = asyncJobService;
        this.documentProcessingService = documentProcessingService;
        this.embeddingService = embeddingService;
        this.documentChunkService = documentChunkService;
    }

    /**
     * 同步：校验、落盘、插元数据、提交 {@code kb_ingest}。不解析、不 embedding。
     */
    public List<DocumentMeta> accept(String kbId, List<MultipartFile> files) {
        if (!StringUtils.hasText(kbId)) {
            throw new IllegalArgumentException("必须绑定知识库");
        }
        KnowledgeBase kb = knowledgeBaseMapper.selectById(kbId.trim());
        if (kb == null) {
            throw new IllegalArgumentException("知识库不存在");
        }
        List<MultipartFile> valid = nonEmptyFiles(files);
        if (valid.isEmpty()) {
            throw new IllegalArgumentException("请选择文件");
        }
        if (valid.size() > ingestProperties.getMaxFilesPerRequest()) {
            throw new IllegalArgumentException("单次最多上传 " + ingestProperties.getMaxFilesPerRequest() + " 个文件");
        }
        for (MultipartFile file : valid) {
            validateOne(file);
        }

        List<DocumentMeta> accepted = new ArrayList<>(valid.size());
        for (MultipartFile file : valid) {
            accepted.add(acceptOne(kbId.trim(), file, null));
        }
        return accepted;
    }

    /** 本地派生文档（可带篇章标识，用于角色目录自动知识库单库多文档）。 */
    public record LocalDocumentFile(Path path, String arc) {
    }

    /**
     * 服务端本地文件入库（角色扮演自动知识库用）：校验路径、扩展名与单文件上限后复用 {@link #accept}。
     * 不经过 HTTP Multipart，不修改源文件（acceptOne 会复制到知识库存储）。
     */
    public List<DocumentMeta> acceptLocalFiles(String kbId, List<Path> paths) {
        if (paths == null || paths.isEmpty()) {
            throw new IllegalArgumentException("请选择文件");
        }
        List<LocalDocumentFile> files = new ArrayList<>(paths.size());
        for (Path path : paths) {
            files.add(new LocalDocumentFile(path, null));
        }
        return acceptLocalFilesWithArcs(kbId, files);
    }

    /**
     * 服务端本地文件入库（可逐文件带 arc 元数据）：校验知识库、路径、扩展名与单文件上限后逐个登记并提交 kb_ingest。
     * 用于角色目录自动知识库：一个知识库内按 arc 放多个文档，检索时按当前篇章过滤。
     */
    public List<DocumentMeta> acceptLocalFilesWithArcs(String kbId, List<LocalDocumentFile> docs) {
        if (!StringUtils.hasText(kbId)) {
            throw new IllegalArgumentException("必须绑定知识库");
        }
        KnowledgeBase kb = knowledgeBaseMapper.selectById(kbId.trim());
        if (kb == null) {
            throw new IllegalArgumentException("知识库不存在");
        }
        if (docs == null || docs.isEmpty()) {
            throw new IllegalArgumentException("请选择文件");
        }
        if (docs.size() > ingestProperties.getMaxFilesPerRequest()) {
            throw new IllegalArgumentException("单次最多上传 " + ingestProperties.getMaxFilesPerRequest() + " 个文件");
        }
        // 1. 先校验全部本地路径并构造 MultipartFile 适配器，避免中途失败已落盘
        List<MultipartFile> files = new ArrayList<>(docs.size());
        List<String> arcs = new ArrayList<>(docs.size());
        for (LocalDocumentFile doc : docs) {
            if (doc == null || doc.path() == null) {
                throw new IllegalArgumentException("文件路径不能为空");
            }
            Path path = doc.path().toAbsolutePath().normalize();
            if (!Files.isRegularFile(path)) {
                throw new IllegalArgumentException("文件不存在：" + path);
            }
            String filename = path.getFileName().toString();
            String ext = extensionOf(filename);
            if (!ingestProperties.allowedExtSet().contains(ext)) {
                throw new IllegalArgumentException("不支持的文件类型: " + ext);
            }
            long size;
            try {
                size = Files.size(path);
            } catch (IOException exception) {
                throw new IllegalStateException("读取文件失败：" + filename, exception);
            }
            if (size <= 0) {
                throw new IllegalArgumentException("空文件非法！");
            }
            if (size > ingestProperties.maxFileSizeBytes()) {
                throw new IllegalArgumentException("单文件不能超过 " + ingestProperties.getMaxFileSizeMb() + "MB");
            }
            MultipartFile file = new LocalPathMultipartFile(path, filename, size);
            validateOne(file);
            files.add(file);
            arcs.add(doc.arc());
        }
        // 2. 逐个登记（落盘 + document_meta + 异步 kb_ingest）
        List<DocumentMeta> accepted = new ArrayList<>(files.size());
        for (int i = 0; i < files.size(); i++) {
            accepted.add(acceptOne(kbId.trim(), files.get(i), arcs.get(i)));
        }
        return accepted;
    }

    /**
     * Job 线程：清旧向量与切段表 → 读盘切段写摘要 → 写入 document_chunk → 分批 embedding → READY / FAILED。
     */
    public void ingest(String documentId) throws Exception {
        if (!StringUtils.hasText(documentId)) {
            throw new IllegalArgumentException("documentId 不能为空");
        }
        DocumentMeta meta = documentMetaMapper.selectById(documentId);
        if (meta == null) {
            throw new IllegalStateException("文档不存在: " + documentId);
        }
        if (!StringUtils.hasText(meta.getStoragePath())) {
            markFailed(documentId, "未找到落盘文件");
            throw new IllegalStateException("未找到落盘文件: " + documentId);
        }
        Path path = Path.of(meta.getStoragePath());
        if (!Files.isRegularFile(path)) {
            markFailed(documentId, "落盘文件丢失");
            throw new IllegalStateException("落盘文件丢失: " + path);
        }

        // 删旧向量与切段表：重跑时避免新旧切段并存；首次入库 chunkCount=0 为空操作
        int oldChunks = meta.getChunkCount() != null ? meta.getChunkCount() : 0;
        embeddingService.deleteByDocumentId(documentId, oldChunks);
        documentChunkService.deleteByDocumentId(documentId);
        clearChunkCount(documentId);

        KnowledgeBase kb = knowledgeBaseMapper.selectById(meta.getKbId());
        int chunkSize = KnowledgeBaseSettings.chunkSizeOrDefault(kb != null ? kb.getChunkSize() : null);
        int chunkOverlap = KnowledgeBaseSettings.chunkOverlapOrDefault(kb != null ? kb.getChunkOverlap() : null);

        int written = 0;
        try {
            // 1. 按知识库当前策略解析/切分/LLM 增强
            ProcessingProfile profile = documentProcessingService.resolveProfile(
                    kb != null ? kb.getParseMode() : null,
                    kb != null ? kb.getChunkStrategy() : null,
                    chunkSize, chunkOverlap,
                    kb != null && Boolean.TRUE.equals(kb.getLlmDocumentEnabled()),
                    kb != null ? kb.getLlmChunkMode() : null,
                    kb != null ? kb.getLlmPrompt() : null);
            byte[] bytes = Files.readAllBytes(path);
            ProcessedDocument processed = documentProcessingService.process(new DocumentProcessingRequest(
                    documentId, meta.getKbId(),
                    new DocumentSource(meta.getFilename(), bytes), profile, true));
            // 2. 记录处理快照与告警，便于追溯旧文档按哪套策略生成
            updateProcessingMeta(meta, processed);
            // 3. 转向量段并双写切段表
            List<Document> segments = toVectorSegments(documentId, meta.getKbId(), processed, meta.getArc());
            documentChunkService.replaceProcessed(documentId, meta.getKbId(), processed.getChunks());
            written = embeddingService.storeSegmentsBatched(
                    segments, ingestProperties.getEmbedBatchSize());
            markReady(documentId, written);
            log.info("文档入库成功 documentId={} chunks={} warnings={}", documentId, written,
                    processed.getWarnings().size());
        } catch (EmbeddingService.PartialEmbedException e) {
            // 失败回滚：只删本轮已写入的向量，并清切段表
            written = e.written();
            embeddingService.deleteByDocumentId(documentId, written);
            documentChunkService.deleteByDocumentId(documentId);
            String msg = truncateError(e.getMessage());
            markFailed(documentId, msg);
            throw e;
        } catch (Exception e) {
            // 失败回滚：只删本轮已写入的向量，并清切段表
            if (written > 0) {
                embeddingService.deleteByDocumentId(documentId, written);
            }
            documentChunkService.deleteByDocumentId(documentId);
            String msg = truncateError(e.getMessage());
            markFailed(documentId, msg);
            throw e;
        }
    }

    /** 把处理产物转为现有向量 Document：embeddingText 入库，原文/摘要/结构元数据进 metadata。 */
    private static List<Document> toVectorSegments(String documentId, String kbId,
                                                   ProcessedDocument processed, String arc) {
        List<Document> segments = new ArrayList<>();
        List<ProcessedChunk> chunks = processed.getChunks();
        for (int i = 0; i < chunks.size(); i++) {
            ProcessedChunk chunk = chunks.get(i);
            Map<String, Object> meta = new java.util.HashMap<>();
            meta.put(KnowledgeMetadataKeys.FILENAME, processed.getFilename());
            meta.put(KnowledgeMetadataKeys.DOCUMENT_ID, documentId);
            if (kbId != null && !kbId.isEmpty()) {
                meta.put(KnowledgeMetadataKeys.KB_ID, kbId);
            }
            if (StringUtils.hasText(arc)) {
                meta.put(KnowledgeMetadataKeys.ARC, arc.trim());
            }
            meta.put(KnowledgeMetadataKeys.ORIGINAL,
                    chunk.getText() == null ? "" : chunk.getText());
            if (StringUtils.hasText(chunk.getSummary())) {
                meta.put(KnowledgeMetadataKeys.SUMMARY, chunk.getSummary());
            }
            if (StringUtils.hasText(chunk.getSectionPath())) {
                meta.put(KnowledgeMetadataKeys.SECTION_PATH, chunk.getSectionPath());
            }
            if (chunk.getPageStart() != null) {
                meta.put(KnowledgeMetadataKeys.PAGE_START, chunk.getPageStart());
            }
            if (chunk.getPageEnd() != null) {
                meta.put(KnowledgeMetadataKeys.PAGE_END, chunk.getPageEnd());
            }
            if (StringUtils.hasText(chunk.getChunkType())) {
                meta.put(KnowledgeMetadataKeys.CHUNK_TYPE, chunk.getChunkType());
            }
            if (chunk.getMetadata() != null) {
                meta.putAll(chunk.getMetadata());
            }
            String segmentId = UUID.nameUUIDFromBytes(
                    (documentId + "_" + i).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
            String content = StringUtils.hasText(chunk.getEmbeddingText())
                    ? chunk.getEmbeddingText() : chunk.getText();
            segments.add(new Document(segmentId, content == null ? "" : content, meta));
        }
        return segments;
    }

    /** 写入处理 profile 快照、文档级 LLM 元数据与警告到 document_meta。 */
    private void updateProcessingMeta(DocumentMeta meta, ProcessedDocument processed) {
        DocumentMeta snapshot = new DocumentMeta();
        snapshot.setId(meta.getId());
        snapshot.setProcessorVersion(DocumentProcessingService.PROCESSOR_VERSION);
        snapshot.setProcessingProfile(DocumentProcessingService.profileSnapshot(processed.getProfile()));
        snapshot.setLlmMetadata(llmMetadataOf(processed));
        snapshot.setProcessingWarnings(new ArrayList<>(processed.getWarnings()));
        documentMetaMapper.updateById(snapshot);
    }

    /** 文档级元数据转为可写入 JSONB 的 Map。 */
    private static Map<String, Object> llmMetadataOf(ProcessedDocument processed) {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        var metadata = processed.getMetadata();
        if (metadata != null) {
            map.put("title", metadata.getTitle());
            map.put("summary", metadata.getSummary());
            map.put("tags", metadata.getTags());
            map.put("businessFields", metadata.getBusinessFields());
        }
        return map;
    }

    /**
     * 同步：校验已有文档与落盘文件，提交 kb_ingest 重新向量化。不解析、不 embedding。
     */
    public DocumentMeta submitReindex(String documentId) {
        if (!StringUtils.hasText(documentId)) {
            throw new IllegalArgumentException("documentId 不能为空");
        }
        DocumentMeta meta = documentMetaMapper.selectById(documentId.trim());
        if (meta == null) {
            throw new IllegalArgumentException("文档不存在");
        }
        if (DocumentMeta.STATUS_PROCESSING.equals(meta.getStatus())) {
            throw new IllegalArgumentException("文档正在处理中");
        }
        if (!DocumentMeta.STATUS_READY.equals(meta.getStatus())
                && !DocumentMeta.STATUS_FAILED.equals(meta.getStatus())) {
            throw new IllegalArgumentException("文档正在处理中");
        }
        if (!StringUtils.hasText(meta.getStoragePath())) {
            throw new IllegalArgumentException("落盘文件丢失，请重新上传");
        }
        Path path = Path.of(meta.getStoragePath());
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("落盘文件丢失，请重新上传");
        }
        if (hasActiveIngestJob(meta.getId())) {
            throw new IllegalArgumentException("文档正在处理中");
        }

        markProcessing(meta.getId());
        String payload = toPayload(meta.getKbId(), meta.getId(), meta.getStoragePath(), meta.getFilename());
        asyncJobService.submit(JOB_TYPE, "重新向量化：" + meta.getFilename(), meta.getId(), payload);
        return documentMetaMapper.selectById(meta.getId());
    }

    /**
     * 删文档：先清向量与切段表，再删落盘文件与元数据。
     */
    public void deleteDocument(String id) {
        DocumentMeta meta = documentMetaMapper.selectById(id);
        if (meta == null) {
            return;
        }
        int chunks = meta.getChunkCount() != null ? meta.getChunkCount() : 0;
        embeddingService.deleteByDocumentId(meta.getId(), chunks);
        documentChunkService.deleteByDocumentId(meta.getId());
        deleteStoredFile(meta);
        documentMetaMapper.deleteById(id);
    }

    public void deleteStoredFiles(List<DocumentMeta> docs) {
        if (docs == null) {
            return;
        }
        for (DocumentMeta doc : docs) {
            deleteStoredFile(doc);
        }
    }

    /**
     * 启动回收：kb_ingest 已 FAILED 且文档仍 PROCESSING 的标失败（不重跑）。
     */
    public int failDocumentsForFailedIngestJobs() {
        LambdaQueryWrapper<AsyncJob> q = new LambdaQueryWrapper<>();
        q.eq(AsyncJob::getJobType, JOB_TYPE)
                .eq(AsyncJob::getStatus, AsyncJob.STATUS_FAILED)
                .isNotNull(AsyncJob::getRefId);
        List<AsyncJob> jobs = asyncJobMapper.selectList(q);
        Set<String> refIds = new LinkedHashSet<>();
        for (AsyncJob job : jobs) {
            if (StringUtils.hasText(job.getRefId())) {
                refIds.add(job.getRefId().trim());
            }
        }
        int n = 0;
        for (String refId : refIds) {
            DocumentMeta meta = documentMetaMapper.selectById(refId);
            if (meta == null || !DocumentMeta.STATUS_PROCESSING.equals(meta.getStatus())) {
                continue;
            }
            markFailed(refId, "任务超时或进程中断");
            n++;
        }
        if (n > 0) {
            log.warn("已将 {} 条卡住的入库文档标为 FAILED", n);
        }
        return n;
    }

    public void deleteStoredFile(DocumentMeta meta) {
        if (meta == null || !StringUtils.hasText(meta.getStoragePath())) {
            return;
        }
        try {
            Path file = Path.of(meta.getStoragePath());
            Files.deleteIfExists(file);
            Path parent = file.getParent();
            if (parent != null) {
                try (var stream = Files.list(parent)) {
                    if (stream.findAny().isEmpty()) {
                        Files.deleteIfExists(parent);
                    }
                }
            }
        } catch (Exception e) {
            log.warn("删除落盘文件失败 path={}: {}", meta.getStoragePath(), e.getMessage());
        }
    }

    private DocumentMeta acceptOne(String kbId, MultipartFile file, String arc) {
        String filename = file.getOriginalFilename();
        String docId = UUID.randomUUID().toString();
        String safeName = safeFilename(filename);
        Path dest = Path.of(ingestProperties.getRoot(), kbId, docId, safeName).toAbsolutePath().normalize();
        try {
            Files.createDirectories(dest.getParent());
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, dest, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (Exception e) {
            throw new IllegalStateException("文件落盘失败: " + filename, e);
        }

        String ext = extensionOf(filename);
        DocumentMeta meta = new DocumentMeta();
        meta.setId(docId);
        meta.setKbId(kbId);
        meta.setFilename(filename);
        meta.setFileSize(file.getSize());
        meta.setFileType(ext);
        meta.setChunkCount(0);
        meta.setStatus(DocumentMeta.STATUS_PROCESSING);
        meta.setStoragePath(dest.toString());
        meta.setArc(StringUtils.hasText(arc) ? arc.trim() : null);
        documentMetaMapper.insert(meta);

        String payload = toPayload(kbId, docId, dest.toString(), filename);
        asyncJobService.submit(JOB_TYPE, "向量化：" + filename, docId, payload);
        return meta;
    }

    private void validateOne(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("空文件非法！");
        }
        String filename = file.getOriginalFilename();
        if (!StringUtils.hasText(filename)) {
            throw new IllegalArgumentException("文件名不能为空！");
        }
        String ext = extensionOf(filename);
        if (!ingestProperties.allowedExtSet().contains(ext)) {
            throw new IllegalArgumentException("不支持的文件类型: " + ext);
        }
        if (file.getSize() > ingestProperties.maxFileSizeBytes()) {
            throw new IllegalArgumentException("单文件不能超过 " + ingestProperties.getMaxFileSizeMb() + "MB");
        }
    }

    private static List<MultipartFile> nonEmptyFiles(List<MultipartFile> files) {
        List<MultipartFile> out = new ArrayList<>();
        if (files == null) {
            return out;
        }
        for (MultipartFile file : files) {
            if (file != null && !file.isEmpty()) {
                out.add(file);
            }
        }
        return out;
    }

    /** 是否已有未结束的 kb_ingest（防连点双任务）。 */
    private boolean hasActiveIngestJob(String documentId) {
        LambdaQueryWrapper<AsyncJob> q = new LambdaQueryWrapper<>();
        q.eq(AsyncJob::getJobType, JOB_TYPE)
                .eq(AsyncJob::getRefId, documentId)
                .in(AsyncJob::getStatus, AsyncJob.STATUS_PENDING, AsyncJob.STATUS_RUNNING);
        Long n = asyncJobMapper.selectCount(q);
        return n != null && n > 0;
    }

    /** 标 PROCESSING 并清空失败信息，保留 chunk_count 直到 Job 删旧向量。 */
    private void markProcessing(String documentId) {
        LambdaUpdateWrapper<DocumentMeta> u = new LambdaUpdateWrapper<>();
        u.eq(DocumentMeta::getId, documentId)
                .set(DocumentMeta::getStatus, DocumentMeta.STATUS_PROCESSING)
                .set(DocumentMeta::getErrorMessage, null);
        documentMetaMapper.update(null, u);
    }

    /** 旧向量已删，分片数归零，避免 FAILED 后列表仍显示旧值。 */
    private void clearChunkCount(String documentId) {
        LambdaUpdateWrapper<DocumentMeta> u = new LambdaUpdateWrapper<>();
        u.eq(DocumentMeta::getId, documentId)
                .set(DocumentMeta::getChunkCount, 0);
        documentMetaMapper.update(null, u);
    }

    private void markReady(String documentId, int chunkCount) {
        LambdaUpdateWrapper<DocumentMeta> u = new LambdaUpdateWrapper<>();
        u.eq(DocumentMeta::getId, documentId)
                .set(DocumentMeta::getStatus, DocumentMeta.STATUS_READY)
                .set(DocumentMeta::getChunkCount, chunkCount)
                .set(DocumentMeta::getErrorMessage, null);
        documentMetaMapper.update(null, u);
    }

    private void markFailed(String documentId, String errorMessage) {
        LambdaUpdateWrapper<DocumentMeta> u = new LambdaUpdateWrapper<>();
        u.eq(DocumentMeta::getId, documentId)
                .set(DocumentMeta::getStatus, DocumentMeta.STATUS_FAILED)
                .set(DocumentMeta::getErrorMessage, truncateError(errorMessage));
        documentMetaMapper.update(null, u);
    }

    private String toPayload(String kbId, String documentId, String storagePath, String filename) {
        try {
            return objectMapper.writeValueAsString(Map.of(
                    KnowledgeMetadataKeys.KB_ID, kbId,
                    KnowledgeMetadataKeys.DOCUMENT_ID, documentId,
                    "storagePath", storagePath,
                    KnowledgeMetadataKeys.FILENAME, filename));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("序列化入库 payload 失败", e);
        }
    }

    /** 把本地 Path 适配成 MultipartFile 供既有 accept/acceptOne 复用，不读取整文件到内存。 */
    private static final class LocalPathMultipartFile implements MultipartFile {
        private final Path path;
        private final String originalFilename;
        private final long size;

        private LocalPathMultipartFile(Path path, String originalFilename, long size) {
            this.path = path;
            this.originalFilename = originalFilename;
            this.size = size;
        }

        @Override
        public String getName() {
            return "files";
        }

        @Override
        public String getOriginalFilename() {
            return originalFilename;
        }

        @Override
        public String getContentType() {
            return null;
        }

        @Override
        public boolean isEmpty() {
            return size <= 0;
        }

        @Override
        public long getSize() {
            return size;
        }

        @Override
        public byte[] getBytes() throws IOException {
            return Files.readAllBytes(path);
        }

        @Override
        public InputStream getInputStream() throws IOException {
            return Files.newInputStream(path);
        }

        @Override
        public void transferTo(File dest) throws IOException, IllegalStateException {
            Files.copy(path, dest.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
    }

    static String safeFilename(String original) {
        String name = original == null ? "" : original.replace('\\', '/');
        int slash = name.lastIndexOf('/');
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        name = name.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        return name.isEmpty() ? "unnamed" : name;
    }

    static String extensionOf(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf('.') + 1).toLowerCase();
    }

    private static String truncateError(String msg) {
        if (!StringUtils.hasText(msg)) {
            return "入库失败";
        }
        String t = msg.trim();
        return t.length() <= ERROR_MAX_CHARS ? t : t.substring(0, ERROR_MAX_CHARS);
    }
}
