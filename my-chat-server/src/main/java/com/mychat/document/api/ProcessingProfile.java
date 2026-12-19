package com.mychat.document.api;

/**
 * 文档处理 profile：聊天与知识库使用同一结构，按消费场景解析出不同组合。
 */
public record ProcessingProfile(
        ParseMode parseMode,
        ChunkStrategy chunkStrategy,
        int chunkSize,
        int chunkOverlap,
        boolean llmDocumentEnabled,
        LlmChunkMode llmChunkMode,
        String llmPrompt) {

    /** 聊天上传固定使用的轻量 profile：内置结构化解析、不切块、不调用 LLM。 */
    public static ProcessingProfile chatProfile() {
        return new ProcessingProfile(ParseMode.STRUCTURED, ChunkStrategy.STRUCTURE,
                800, 0, false, LlmChunkMode.OFF, null);
    }
}
