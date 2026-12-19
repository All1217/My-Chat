package com.mychat.service.knowledge;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.mychat.config.IngestProperties;
import com.mychat.document.DocumentProcessingService;
import com.mychat.document.api.DocumentProcessingRequest;
import com.mychat.document.api.ProcessedChunk;
import com.mychat.document.api.ProcessedDocument;
import com.mychat.document.api.ProcessingProfile;
import com.mychat.entity.po.AsyncJob;
import com.mychat.entity.po.DocumentMeta;
import com.mychat.job.AsyncJobService;
import com.mychat.mapper.AsyncJobMapper;
import com.mychat.mapper.DocumentMetaMapper;
import com.mychat.mapper.KnowledgeBaseMapper;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 文档级重新向量化：ingest 先删旧段；submitReindex 拒绝非法状态与缺文件。
 */
class DocumentIngestReindexTest {

    @TempDir
    Path tempDir;

    private DocumentMetaMapper documentMetaMapper;
    private AsyncJobMapper asyncJobMapper;
    private AsyncJobService asyncJobService;
    private EmbeddingService embeddingService;
    private DocumentProcessingService documentProcessingService;
    private DocumentChunkService documentChunkService;
    private DocumentIngestService service;

    /** 无 Spring 时手动登记实体，供 LambdaUpdateWrapper 使用。 */
    @BeforeAll
    static void initMybatisPlusTableInfo() {
        var assistant = new MapperBuilderAssistant(new MybatisConfiguration(), "");
        TableInfoHelper.initTableInfo(assistant, DocumentMeta.class);
        TableInfoHelper.initTableInfo(assistant, AsyncJob.class);
    }

    @BeforeEach
    void setUp() {
        IngestProperties ingestProperties = new IngestProperties();
        ingestProperties.setEmbedBatchSize(32);
        KnowledgeBaseMapper knowledgeBaseMapper = mock(KnowledgeBaseMapper.class);
        documentMetaMapper = mock(DocumentMetaMapper.class);
        asyncJobMapper = mock(AsyncJobMapper.class);
        asyncJobService = mock(AsyncJobService.class);
        embeddingService = mock(EmbeddingService.class);
        documentProcessingService = mock(DocumentProcessingService.class);
        documentChunkService = mock(DocumentChunkService.class);
        when(documentProcessingService.resolveProfile(any(), any(), anyInt(), anyInt(),
                anyBoolean(), any(), any())).thenReturn(ProcessingProfile.chatProfile());
        ProcessedDocument processed = new ProcessedDocument();
        processed.setFilename("a.txt");
        processed.setProfile(ProcessingProfile.chatProfile());
        ProcessedChunk chunk = new ProcessedChunk();
        chunk.setText("知识库入库测试段落。");
        chunk.setEmbeddingText("知识库入库测试段落。");
        processed.setChunks(List.of(chunk));
        when(documentProcessingService.process(any(DocumentProcessingRequest.class))).thenReturn(processed);
        service = new DocumentIngestService(
                ingestProperties,
                knowledgeBaseMapper,
                documentMetaMapper,
                asyncJobMapper,
                asyncJobService,
                documentProcessingService,
                embeddingService,
                documentChunkService);
        when(knowledgeBaseMapper.selectById(any())).thenReturn(null);
        when(embeddingService.storeSegmentsBatched(anyList(), anyInt())).thenAnswer(inv -> {
            List<?> segments = inv.getArgument(0);
            return segments.size();
        });
    }

    /** ingest 须按旧 chunkCount 删向量，再写入新段。 */
    @Test
    void ingestDeletesOldSegmentsBeforeStoring() throws Exception {
        Path file = tempDir.resolve("a.txt");
        Files.writeString(file, "知识库入库测试段落。".repeat(80));
        DocumentMeta meta = readyMeta("doc-1", file);
        meta.setChunkCount(5);
        when(documentMetaMapper.selectById("doc-1")).thenReturn(meta);

        service.ingest("doc-1");

        InOrder order = inOrder(embeddingService, documentChunkService, documentProcessingService);
        order.verify(embeddingService).deleteByDocumentId("doc-1", 5);
        order.verify(documentChunkService).deleteByDocumentId("doc-1");
        order.verify(documentProcessingService).process(any(DocumentProcessingRequest.class));
        order.verify(documentChunkService).replaceProcessed(eq("doc-1"), eq("kb-1"), anyList());
        order.verify(embeddingService).storeSegmentsBatched(anyList(), eq(32));
    }

    /** PROCESSING 文档不可再提交重跑。 */
    @Test
    void submitReindexRejectsProcessing() {
        DocumentMeta meta = new DocumentMeta();
        meta.setId("doc-1");
        meta.setStatus(DocumentMeta.STATUS_PROCESSING);
        meta.setStoragePath(tempDir.resolve("missing.txt").toString());
        when(documentMetaMapper.selectById("doc-1")).thenReturn(meta);

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class, () -> service.submitReindex("doc-1"));
        assertEquals("文档正在处理中", ex.getMessage());
        verify(asyncJobService, never()).submit(any(), any(), any(), any());
    }

    /** 落盘文件不存在时提示重新上传。 */
    @Test
    void submitReindexRejectsMissingFile() {
        DocumentMeta meta = readyMeta("doc-1", tempDir.resolve("gone.txt"));
        when(documentMetaMapper.selectById("doc-1")).thenReturn(meta);

        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class, () -> service.submitReindex("doc-1"));
        assertEquals("落盘文件丢失，请重新上传", ex.getMessage());
        verify(asyncJobService, never()).submit(any(), any(), any(), any());
    }

    /** 合法 READY 文档提交 kb_ingest，标题为重新向量化。 */
    @Test
    void submitReindexSubmitsKbIngestJob() throws Exception {
        Path file = tempDir.resolve("notes.md");
        Files.writeString(file, "hello");
        DocumentMeta meta = readyMeta("doc-1", file);
        when(documentMetaMapper.selectById("doc-1")).thenReturn(meta);
        when(asyncJobMapper.selectCount(any())).thenReturn(0L);

        service.submitReindex("doc-1");

        verify(asyncJobService).submit(
                eq(DocumentIngestService.JOB_TYPE),
                eq("重新向量化：notes.md"),
                eq("doc-1"),
                any());
    }

    /** embedding 失败须再删切段表，避免只读列表残留。 */
    @Test
    void ingestDeletesChunksWhenEmbedFails() throws Exception {
        Path file = tempDir.resolve("b.txt");
        Files.writeString(file, "知识库入库测试段落。".repeat(80));
        DocumentMeta meta = readyMeta("doc-1", file);
        when(documentMetaMapper.selectById("doc-1")).thenReturn(meta);
        when(embeddingService.storeSegmentsBatched(anyList(), anyInt()))
                .thenThrow(new EmbeddingService.PartialEmbedException(2, new RuntimeException("embed fail")));

        assertThrows(EmbeddingService.PartialEmbedException.class, () -> service.ingest("doc-1"));

        verify(documentChunkService).replaceProcessed(eq("doc-1"), eq("kb-1"), anyList());
        verify(documentChunkService, times(2)).deleteByDocumentId("doc-1");
    }

    /** 删文档时同步清切段表。 */
    @Test
    void deleteDocumentAlsoDeletesChunks() {
        DocumentMeta meta = readyMeta("doc-1", tempDir.resolve("gone.txt"));
        when(documentMetaMapper.selectById("doc-1")).thenReturn(meta);

        service.deleteDocument("doc-1");

        verify(documentChunkService).deleteByDocumentId("doc-1");
        verify(embeddingService).deleteByDocumentId("doc-1", 3);
        verify(documentMetaMapper).deleteById("doc-1");
    }

    private static DocumentMeta readyMeta(String id, Path file) {
        DocumentMeta meta = new DocumentMeta();
        meta.setId(id);
        meta.setKbId("kb-1");
        meta.setFilename(file.getFileName().toString());
        meta.setStatus(DocumentMeta.STATUS_READY);
        meta.setChunkCount(3);
        meta.setStoragePath(file.toString());
        return meta;
    }
}
