package com.mychat.service.knowledge.api;

import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.Data;

import java.util.List;

/**
 * 知识库检索命中：兼容召回测试与聊天引用的既有字段，并补充评估/优化所需标识。
 */
@Data
@JsonInclude(JsonInclude.Include.NON_NULL)
public class RetrievalHit {

    /** 向量命中引用。 */
    public static final String KIND_CHUNK = "chunk";

    /** 文档目录兜底引用（总览问 / 0 hit）。 */
    public static final String KIND_CATALOG = "catalog";

    /** 片段正文（聊天引用侧会截短）。 */
    private String text;

    /** 相似度分数，越高越相关；目录引用为空。 */
    private Double score;

    /** 来源文件名。 */
    private String filename;

    /** 文档元数据 ID。 */
    private String documentId;

    /** 所属知识库 ID。 */
    private String kbId;

    /** 切段/向量段 ID，便于后续 chunk 级评估。 */
    private String chunkId;

    /** 父块 ID，父子块扩展预留；当前为空。 */
    private String parentId;

    /** 入库时生成的 chunk 摘要；旧向量可能为空。 */
    private String summary;

    /** 引用来源类型：chunk 或 catalog。 */
    private String kind;

    /** 命中排名，从 1 开始；目录引用为空。 */
    private Integer rank;

    /** Multi-Query RRF 融合分；仅多查询融合结果填充。 */
    private Double fusionScore;

    /** 向量通道原始相似度；仅混合检索命中时填充。 */
    private Double vectorScore;

    /** 关键词通道词覆盖分；仅关键词/混合命中时填充。 */
    private Double keywordScore;

    /** 命中来源通道（vector / keyword），按向量在前顺序去重合并。 */
    private List<String> retrievalSources;

    /** 精排模型相关性分数（百炼 relevance_score，单次请求内相对分）；仅成功精排时填充。 */
    private Double rerankScore;
}
