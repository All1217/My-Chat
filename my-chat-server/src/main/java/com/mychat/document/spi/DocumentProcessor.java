package com.mychat.document.spi;

import com.mychat.document.api.DocumentProcessingRequest;
import com.mychat.document.api.ProcessedDocument;

/** 文档处理门面扩展点。 */
public interface DocumentProcessor {

    /** 执行解析 → 清洗 → 可选切分/增强。 */
    ProcessedDocument process(DocumentProcessingRequest request);
}
