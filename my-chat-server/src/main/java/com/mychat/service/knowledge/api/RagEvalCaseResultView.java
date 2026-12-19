package com.mychat.service.knowledge.api;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * 单题评估结果视图，包含题目/期望 chunk/命中快照与指标。
 */
@Data
public class RagEvalCaseResultView {

    private String id;
    private String runId;
    private String caseId;
    private int sequenceNo;
    private String query;
    private String groundTruthAnswer;
    private List<RagEvalExpectedChunk> expectedChunks = new ArrayList<>();
    private List<RetrievalHit> hits = new ArrayList<>();
    private int hitCount;
    private List<String> matchedChunkIds = new ArrayList<>();
    private List<String> missedChunkIds = new ArrayList<>();
    private boolean rewriteFallback;
    private boolean keywordFallback;
    private boolean rerankFallback;
    private List<String> effectiveQueries = new ArrayList<>();
    private double recallAtK;
    private double precisionAtK;
    private double reciprocalRank;
    private double ndcgAtK;
    private String errorMessage;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;
}
