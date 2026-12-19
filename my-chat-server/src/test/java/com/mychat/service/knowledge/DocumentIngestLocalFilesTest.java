package com.mychat.service.knowledge;

import com.mychat.config.IngestProperties;
import com.mychat.document.DocumentProcessingService;
import com.mychat.entity.po.AsyncJob;
import com.mychat.entity.po.DocumentMeta;
import com.mychat.entity.po.KnowledgeBase;
import com.mychat.job.AsyncJobService;
import com.mychat.mapper.AsyncJobMapper;
import com.mychat.mapper.DocumentMetaMapper;
import com.mychat.mapper.KnowledgeBaseMapper;
import com.mychat.vo.AsyncJobVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** 本地文件入库入口：校验、复制落盘、创建 PROCESSING 元数据并提交 kb_ingest。 */
class DocumentIngestLocalFilesTest {

    @TempDir
    Path tempDir;

    private DocumentIngestService service;
    private DocumentMetaMapper documentMetaMapper;
    private AsyncJobService asyncJobService;

    @BeforeEach
    void setUp() throws Exception {
        IngestProperties properties = new IngestProperties();
        properties.setRoot(tempDir.resolve("ingest").toString());
        KnowledgeBaseMapper kbMapper = mock(KnowledgeBaseMapper.class);
        documentMetaMapper = mock(DocumentMetaMapper.class);
        AsyncJobMapper jobMapper = mock(AsyncJobMapper.class);
        asyncJobService = mock(AsyncJobService.class);
        DocumentProcessingService processingService = mock(DocumentProcessingService.class);
        EmbeddingService embeddingService = mock(EmbeddingService.class);
        DocumentChunkService chunkService = mock(DocumentChunkService.class);
        service = new DocumentIngestService(properties, kbMapper, documentMetaMapper, jobMapper,
                asyncJobService, processingService, embeddingService, chunkService);
        KnowledgeBase kb = new KnowledgeBase();
        kb.setId("kb_1");
        when(kbMapper.selectById("kb_1")).thenReturn(kb);
        when(asyncJobService.submit(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(mock(AsyncJobVO.class));
    }

    private Path writeArcDoc() throws Exception {
        Path dir = Files.createDirectories(tempDir.resolve("derived"));
        Path file = dir.resolve("arc-chapter010.md");
        Files.writeString(file, "# 第一章\n\n徽章被偷了。", StandardCharsets.UTF_8);
        return file;
    }

    @Test
    void shouldAcceptLocalFileAndSubmitIngestJob() throws Exception {
        Path file = writeArcDoc();

        List<DocumentMeta> metas = service.acceptLocalFiles("kb_1", List.of(file));

        assertThat(metas).hasSize(1);
        DocumentMeta meta = metas.get(0);
        assertThat(meta.getKbId()).isEqualTo("kb_1");
        assertThat(meta.getFilename()).isEqualTo("arc-chapter010.md");
        assertThat(meta.getStatus()).isEqualTo(DocumentMeta.STATUS_PROCESSING);
        assertThat(Path.of(meta.getStoragePath())).exists();
        assertThat(Files.readString(Path.of(meta.getStoragePath()))).contains("徽章被偷了");
        verify(documentMetaMapper).insert(any(DocumentMeta.class));
        verify(asyncJobService).submit(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void shouldRejectUnsupportedOrMissingLocalFile() throws Exception {
        Path exe = Files.writeString(tempDir.resolve("bad.exe"), "x");
        assertThatThrownBy(() -> service.acceptLocalFiles("kb_1", List.of(exe)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("不支持的文件类型");
        assertThatThrownBy(() -> service.acceptLocalFiles("kb_1", List.of(tempDir.resolve("missing.md"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("文件不存在");
    }
}
