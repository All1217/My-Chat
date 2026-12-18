package com.mychat.common;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

/**
 * 聊天流与落库轨迹中的引用模型：与旧知识库引用 JSON 字段兼容，避免公共层依赖知识库内部 DTO。
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ChatCitation {

    /** 向量命中引用。 */
    public static final String KIND_CHUNK = "chunk";

    /** 文档目录兜底引用。 */
    public static final String KIND_CATALOG = "catalog";

    private String text;
    private Double score;
    private String filename;
    private String documentId;
    private String kbId;
    private String chunkId;
    private String parentId;
    private String summary;
    private String kind;
    private Integer rank;
}
