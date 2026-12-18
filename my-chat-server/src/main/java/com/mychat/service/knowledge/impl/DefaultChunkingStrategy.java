package com.mychat.service.knowledge.impl;

import com.mychat.service.knowledge.TokenSlidingSplitter;
import com.mychat.service.knowledge.api.spi.ChunkDraft;
import com.mychat.service.knowledge.api.spi.ChunkingOptions;
import com.mychat.service.knowledge.api.spi.ChunkingStrategy;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 默认切分策略：overlap=0 沿用 TokenTextSplitter，overlap>0 沿用 TokenSlidingSplitter。
 */
@Component
public class DefaultChunkingStrategy implements ChunkingStrategy {

    /** 按 token 切分正文并返回有序片段。 */
    @Override
    public List<ChunkDraft> split(String documentId, String content, ChunkingOptions options) {
        if (options.chunkOverlap() <= 0) {
            TokenTextSplitter splitter = TokenTextSplitter.builder()
                    .withChunkSize(options.chunkSize())
                    .build();
            Document document = new Document(documentId, content, Map.of());
            List<Document> parts = splitter.split(document);
            List<ChunkDraft> drafts = new ArrayList<>(parts.size());
            for (Document part : parts) {
                // 保留 Splitter 写入的 parent_document_id / chunk_index / total_chunks 元数据
                drafts.add(new ChunkDraft(part.getText(), part.getMetadata()));
            }
            return drafts;
        }
        List<String> texts = TokenSlidingSplitter.split(content, options.chunkSize(), options.chunkOverlap());
        List<ChunkDraft> drafts = new ArrayList<>(texts.size());
        for (String text : texts) {
            drafts.add(new ChunkDraft(text));
        }
        return drafts;
    }
}
