package com.mychat.document.chunk;

import com.mychat.document.api.ParsedDocument;
import com.mychat.document.api.ProcessedChunk;
import com.mychat.document.api.ProcessingProfile;
import com.mychat.document.spi.DocumentChunker;
import org.springframework.stereotype.Component;
import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** 传统 Token 窗口切分：overlap=0 复用 TokenTextSplitter，>0 用滑窗，保持旧行为。 */
@Component
public class TokenWindowChunker implements DocumentChunker {

    @Override
    public List<ProcessedChunk> chunk(ParsedDocument document, ProcessingProfile profile) {
        String content = document.getBlocks().stream()
                .map(b -> b.getText() == null ? "" : b.getText())
                .filter(s -> !s.isBlank())
                .reduce((a, b) -> a + "\n\n" + b)
                .orElse("");
        if (content.isBlank()) {
            return List.of();
        }
        List<String> texts;
        if (profile.chunkOverlap() <= 0) {
            TokenTextSplitter splitter = TokenTextSplitter.builder()
                    .withChunkSize(profile.chunkSize()).build();
            List<Document> parts = splitter.split(new Document("doc", content, Map.of()));
            texts = parts.stream().map(Document::getText).toList();
        } else {
            texts = TokenTextUtil.split(content, profile.chunkSize(), profile.chunkOverlap());
        }
        List<ProcessedChunk> out = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) {
            ProcessedChunk chunk = new ProcessedChunk();
            chunk.setIndex(i);
            chunk.setText(texts.get(i));
            chunk.setEmbeddingText(texts.get(i));
            chunk.setChunkType("TEXT");
            out.add(chunk);
        }
        return out;
    }
}
