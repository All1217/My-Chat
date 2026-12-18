package com.mychat.service.knowledge.api;

import lombok.Data;

/**
 * 评估用例期望命中的 chunk 引用；输入只要求 chunkId，其余字段由后端解析回填。
 */
@Data
public class RagEvalExpectedChunk {

    /** 切段/向量段 ID。 */
    private String chunkId;

    /** 所属文档 ID。 */
    private String documentId;

    /** 来源文件名。 */
    private String filename;

    /** 切段下标。 */
    private Integer position;
}
