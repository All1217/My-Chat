package com.mychat.service.knowledge.api;

import lombok.Data;

import java.util.List;

/**
 * 新增/编辑评估用例入参。
 */
@Data
public class SaveRagEvalCaseCommand {

    /** 知识库 ID；新增必填，编辑时不可变更。 */
    private String kbId;

    /** 评估问题。 */
    private String query;

    /** 标准答案，可选，供后续生成侧评估使用。 */
    private String groundTruthAnswer;

    /** 期望命中的 chunk 列表。 */
    private List<RagEvalExpectedChunk> expectedChunks;
}
