package com.mychat.service.knowledge.api.spi;

import java.util.Map;

/**
 * 切分产物：文本片段与可选附加 metadata（供父子块等扩展使用）。
 */
public record ChunkDraft(String text, Map<String, Object> extraMetadata) {

    public ChunkDraft {
        extraMetadata = extraMetadata == null ? Map.of() : extraMetadata;
    }

    public ChunkDraft(String text) {
        this(text, Map.of());
    }
}
