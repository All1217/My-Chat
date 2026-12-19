package com.mychat.document.api;

import lombok.Data;

import java.util.LinkedHashMap;
import java.util.Map;

/** 知识库切分与增强后的 chunk：原文与 embeddingText 分离。 */
@Data
public class ProcessedChunk {
    private int index;
    private String text = "";
    private String embeddingText = "";
    private String summary;
    private String contextPrefix;
    private String sectionPath;
    private Integer pageStart;
    private Integer pageEnd;
    private String chunkType = "TEXT";
    private Map<String, Object> metadata = new LinkedHashMap<>();
}
