package com.mychat.document;

import com.mychat.document.api.ChunkStrategy;
import com.mychat.document.api.DocumentProcessingRequest;
import com.mychat.document.api.LlmChunkMode;
import com.mychat.document.api.ParseMode;
import com.mychat.document.api.ProcessedDocument;
import com.mychat.document.api.ProcessingProfile;
import com.mychat.document.spi.DocumentProcessor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 文档处理对外门面：knowledge 与 agent 只依赖本服务，不直接感知解析/切分实现。
 */
@Service
public class DocumentProcessingService {

    public static final String PROCESSOR_VERSION = "v1";

    private final DocumentProcessor processor;

    public DocumentProcessingService(DocumentProcessor processor) {
        this.processor = processor;
    }

    /** 处理文档；聊天与知识库共用同一条流水线。 */
    public ProcessedDocument process(DocumentProcessingRequest request) {
        return processor.process(request);
    }

    /** 聊天上传固定轻量 profile。 */
    public ProcessingProfile chatProfile() {
        return ProcessingProfile.chatProfile();
    }

    /** 按知识库配置解析出已校验的处理 profile。 */
    public ProcessingProfile resolveProfile(String parseMode, String chunkStrategy, int chunkSize,
                                            int chunkOverlap, boolean llmDocumentEnabled,
                                            String llmChunkMode, String llmPrompt) {
        if (chunkSize < 1) {
            throw new IllegalArgumentException("chunkSize 须 ≥ 1");
        }
        if (chunkOverlap < 0 || chunkOverlap >= chunkSize) {
            throw new IllegalArgumentException("chunkOverlap 须 ≥ 0 且小于 chunkSize");
        }
        return new ProcessingProfile(
                ParseMode.fromCode(parseMode == null ? "structured" : parseMode),
                ChunkStrategy.fromCode(chunkStrategy == null ? "structure" : chunkStrategy),
                chunkSize,
                chunkOverlap,
                llmDocumentEnabled,
                LlmChunkMode.fromCode(llmChunkMode == null ? "summary" : llmChunkMode),
                StringUtils.hasText(llmPrompt) ? llmPrompt.trim() : null);
    }

    /** 生成可序列化的处理 profile 快照（不含密钥）。 */
    public static Map<String, Object> profileSnapshot(ProcessingProfile profile) {
        Map<String, Object> snapshot = new LinkedHashMap<>();
        snapshot.put("processorVersion", PROCESSOR_VERSION);
        snapshot.put("parseMode", profile.parseMode().code());
        snapshot.put("chunkStrategy", profile.chunkStrategy().code());
        snapshot.put("chunkSize", profile.chunkSize());
        snapshot.put("chunkOverlap", profile.chunkOverlap());
        snapshot.put("llmDocumentEnabled", profile.llmDocumentEnabled());
        snapshot.put("llmChunkMode", profile.llmChunkMode().code());
        snapshot.put("hasLlmPrompt", StringUtils.hasText(profile.llmPrompt()));
        return snapshot;
    }
}
