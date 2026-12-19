package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.mychat.mapper.typehandler.JsonbListTypeHandler;
import com.mychat.mapper.typehandler.JsonbMapTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * RAG 评估单题结果快照。
 */
@Data
@TableName(value = "rag_eval_case_result", autoResultMap = true)
public class RagEvalCaseResult {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("run_id")
    private String runId;

    @TableField("case_id")
    private String caseId;

    @TableField("sequence_no")
    private Integer sequenceNo;

    @TableField("query")
    private String query;

    @TableField("ground_truth_answer")
    private String groundTruthAnswer;

    @TableField(value = "expected_chunks", typeHandler = JsonbListTypeHandler.class)
    private List<Object> expectedChunks;

    @TableField(value = "hits", typeHandler = JsonbListTypeHandler.class)
    private List<Object> hits;

    @TableField("hit_count")
    private Integer hitCount;

    @TableField(value = "matched_chunk_ids", typeHandler = JsonbListTypeHandler.class)
    private List<Object> matchedChunkIds;

    @TableField(value = "missed_chunk_ids", typeHandler = JsonbListTypeHandler.class)
    private List<Object> missedChunkIds;

    @TableField("rewrite_fallback")
    private Boolean rewriteFallback;

    @TableField("keyword_fallback")
    private Boolean keywordFallback;

    @TableField("rerank_fallback")
    private Boolean rerankFallback;

    @TableField(value = "effective_queries", typeHandler = JsonbListTypeHandler.class)
    private List<Object> effectiveQueries;

    @TableField("recall_at_k")
    private Double recallAtK;

    @TableField("precision_at_k")
    private Double precisionAtK;

    @TableField("reciprocal_rank")
    private Double reciprocalRank;

    @TableField("ndcg_at_k")
    private Double ndcgAtK;

    @TableField(value = "generation_scores", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> generationScores;

    @TableField("error_message")
    private String errorMessage;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;
}
