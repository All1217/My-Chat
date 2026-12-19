package com.mychat.service.knowledge.api;

import lombok.Data;

/**
 * 启动一次评估运行的入参。
 */
@Data
public class StartRagEvalRunCommand {

    private String kbId;
    private Integer topK;
    private Double similarityThreshold;
    private String queryMode;
    private Integer multiQueryCount;
    private Boolean hybridEnabled;
    private String hybridFusion;
    private Double hybridVectorWeight;
    private Double hybridKeywordWeight;
    private Integer hybridRrfK;
    private Integer hybridVectorTopK;
    private Integer hybridKeywordTopK;
    private Double hybridKeywordMinMatch;
    private Boolean rerankEnabled;
    private Integer rerankCandidateTopK;
    private Double rerankScoreThreshold;
}
