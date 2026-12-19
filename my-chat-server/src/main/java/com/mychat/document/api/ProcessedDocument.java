package com.mychat.document.api;

import lombok.Data;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 文档处理最终产物：聊天取 contextText，知识库取 chunks 与元数据。 */
@Data
public class ProcessedDocument {
    private String documentId;
    private String filename;
    private Instant processedAt;
    private ProcessingProfile profile;
    private List<DocumentBlock> blocks = new ArrayList<>();
    private String contextText = "";
    private List<ProcessedChunk> chunks = new ArrayList<>();
    private DocumentMetadata metadata = new DocumentMetadata();
    private List<String> warnings = new ArrayList<>();
}
