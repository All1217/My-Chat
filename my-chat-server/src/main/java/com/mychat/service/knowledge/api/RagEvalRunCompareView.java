package com.mychat.service.knowledge.api;

import lombok.Data;

/**
 * 同知识库两次已完成评估运行的指标对比。
 */
@Data
public class RagEvalRunCompareView {

    private RagEvalRunSummaryView base;
    private RagEvalRunSummaryView target;
    private RagEvalMetricDelta recallAtK;
    private RagEvalMetricDelta precisionAtK;
    private RagEvalMetricDelta mrr;
    private RagEvalMetricDelta ndcgAtK;
}
