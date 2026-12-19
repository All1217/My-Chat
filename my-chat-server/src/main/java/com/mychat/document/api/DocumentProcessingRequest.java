package com.mychat.document.api;

/** 文档处理入参。 */
public record DocumentProcessingRequest(
        String documentId,
        String kbId,
        DocumentSource source,
        ProcessingProfile profile,
        boolean chunkRequired) {
}
