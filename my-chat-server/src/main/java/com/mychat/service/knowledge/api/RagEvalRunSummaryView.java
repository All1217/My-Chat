package com.mychat.service.knowledge.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 评估运行摘要视图。
 */
@Data
public class RagEvalRunSummaryView {

    private String id;
    private String kbId;
    private String jobId;
    private String status;
    private String strategyId;
    private int topK;
    private double similarityThreshold;
    private String metricVersion;
    private int caseCount;
    private String queryMode;
    private int multiQueryCount;
    private int queryFallbackCount;
    private int keywordFallbackCount;
    private Boolean hybridEnabled;
    private String hybridFusion;
    private double hybridVectorWeight;
    private double hybridKeywordWeight;
    private int hybridRrfK;
    private int hybridVectorTopK;
    private int hybridKeywordTopK;
    private double hybridKeywordMinMatch;
    private Boolean rerankEnabled;
    private int rerankCandidateTopK;
    private double rerankScoreThreshold;
    private String rerankModel;
    private int rerankFallbackCount;
    private Double recallAtK;
    private Double precisionAtK;
    private Double mrr;
    private Double ndcgAtK;
    private String errorMessage;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime startedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime finishedAt;
}
