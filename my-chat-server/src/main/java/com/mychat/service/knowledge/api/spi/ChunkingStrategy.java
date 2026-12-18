package com.mychat.service.knowledge.api.spi;

import java.util.List;

/**
 * 入库切分扩展点：后续父子块可提供新实现，默认实现保持当前 token 切分行为。
 */
public interface ChunkingStrategy {

    /** 把文档正文切成有序片段。 */
    List<ChunkDraft> split(String documentId, String content, ChunkingOptions options);
}
