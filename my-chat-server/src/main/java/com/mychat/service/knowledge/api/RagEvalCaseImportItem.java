package com.mychat.service.knowledge.api;

import lombok.Data;

import java.util.List;

/**
 * 评估用例导入/导出的交换条目。
 */
@Data
public class RagEvalCaseImportItem {

    private String query;
    private String groundTruthAnswer;
    private List<RagEvalExpectedChunk> expectedChunks;
}
