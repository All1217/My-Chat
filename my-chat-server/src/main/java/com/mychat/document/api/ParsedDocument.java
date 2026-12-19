package com.mychat.document.api;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 解析与清洗后的中间表示。 */
@Data
public class ParsedDocument {
    private String filename;
    private DocumentMetadata metadata = new DocumentMetadata();
    private List<DocumentBlock> blocks = new ArrayList<>();
    private List<String> warnings = new ArrayList<>();
}
