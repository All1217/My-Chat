package com.mychat.document.spi;

import com.mychat.document.api.ParsedDocument;
import com.mychat.document.api.ProcessedChunk;
import com.mychat.document.api.ProcessingProfile;

import java.util.List;

/** 文档/块增强阶段（LLM 摘要、上下文前缀、业务元数据）。 */
public interface DocumentEnricher {

    /** 就地向 chunks 写入增强内容，并把警告追加到 parsed.warnings。 */
    void enrich(ParsedDocument parsed, List<ProcessedChunk> chunks, ProcessingProfile profile);
}
