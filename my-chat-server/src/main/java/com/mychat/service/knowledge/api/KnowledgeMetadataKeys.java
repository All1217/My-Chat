package com.mychat.service.knowledge.api;

/**
 * 知识库向量 metadata 字段约定：统一 key，避免检索、入库与上下文装配各处硬编码。
 */
public final class KnowledgeMetadataKeys {

    public static final String KB_ID = "kbId";
    public static final String DOCUMENT_ID = "documentId";
    public static final String FILENAME = "filename";
    public static final String SUMMARY = "summary";
    public static final String ORIGINAL = "original";
    public static final String SCORE = "score";
    public static final String DISTANCE = "distance";
    /** 父子块预留：父块 ID，当前普通切段为空。 */
    public static final String PARENT_ID = "parentId";
    public static final String SECTION_PATH = "sectionPath";
    public static final String PAGE_START = "pageStart";
    public static final String PAGE_END = "pageEnd";
    public static final String CHUNK_TYPE = "chunkType";
    /** 可选篇章标识（角色目录自动知识库按 arc 入库）。 */
    public static final String ARC = "arc";

    private KnowledgeMetadataKeys() {
    }
}
