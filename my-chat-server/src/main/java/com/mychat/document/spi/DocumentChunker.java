package com.mychat.document.spi;

import com.mychat.document.api.ParsedDocument;
import com.mychat.document.api.ProcessedChunk;
import com.mychat.document.api.ProcessingProfile;

import java.util.List;

/** 文档切分策略扩展点。 */
public interface DocumentChunker {

    /** 将解析块切分为 chunk 列表。 */
    List<ProcessedChunk> chunk(ParsedDocument document, ProcessingProfile profile);
}
