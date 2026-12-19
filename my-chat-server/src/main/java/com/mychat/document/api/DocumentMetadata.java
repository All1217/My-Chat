package com.mychat.document.api;

import lombok.Data;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 文档级元数据；LLM 增强只写这里，不改动原文。 */
@Data
public class DocumentMetadata {
    private String title;
    private String summary;
    private List<String> tags = new ArrayList<>();
    private Map<String, Object> businessFields = new LinkedHashMap<>();
}
