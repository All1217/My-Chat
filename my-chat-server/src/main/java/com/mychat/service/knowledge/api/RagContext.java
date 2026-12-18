package com.mychat.service.knowledge.api;

import com.mychat.service.knowledge.api.RetrievalHit;
import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 问答用检索上下文：prompt 给模型，citations 给 UI 来源文件名。
 */
public record RagContext(
        String promptBlock,
        boolean catalogUsed,
        int chunkHits,
        List<RetrievalHit> citations) {

    /**
     * 空上下文占位，无引用来源。
     */
    public static RagContext empty(String message) {
        String text = StringUtils.hasText(message) ? message : "【检索上下文为空】";
        return new RagContext(text, false, 0, List.of());
    }
}
