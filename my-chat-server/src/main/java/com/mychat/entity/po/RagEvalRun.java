package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.mychat.mapper.typehandler.JsonbMapTypeHandler;
import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * RAG 评估运行：配置快照、汇总检索指标与生成的预留字段。
 */
@Data
@TableName(value = "rag_eval_run", autoResultMap = true)
public class RagEvalRun {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_SUCCEEDED = "SUCCEEDED";
    public static final String STATUS_FAILED = "FAILED";

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("kb_id")
    private String kbId;

    @TableField("job_id")
    private String jobId;

    @TableField("status")
    private String status;

    @TableField("strategy_id")
    private String strategyId;

    @TableField("top_k")
    private Integer topK;

    @TableField("similarity_threshold")
    private Double similarityThreshold;

    @TableField("metric_version")
    private String metricVersion;

    @TableField(value = "config_snapshot", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> configSnapshot;

    @TableField("case_count")
    private Integer caseCount;

    @TableField("query_mode")
    private String queryMode;

    @TableField("multi_query_count")
    private Integer multiQueryCount;

    @TableField("query_fallback_count")
    private Integer queryFallbackCount;

    @TableField("keyword_fallback_count")
    private Integer keywordFallbackCount;

    @TableField("hybrid_enabled")
    private Boolean hybridEnabled;

    @TableField("hybrid_fusion")
    private String hybridFusion;

    @TableField("hybrid_vector_weight")
    private Double hybridVectorWeight;

    @TableField("hybrid_keyword_weight")
    private Double hybridKeywordWeight;

    @TableField("hybrid_rrf_k")
    private Integer hybridRrfK;

    @TableField("hybrid_vector_top_k")
    private Integer hybridVectorTopK;

    @TableField("hybrid_keyword_top_k")
    private Integer hybridKeywordTopK;

    @TableField("hybrid_keyword_min_match")
    private Double hybridKeywordMinMatch;

    @TableField("rerank_enabled")
    private Boolean rerankEnabled;

    @TableField("rerank_candidate_top_k")
    private Integer rerankCandidateTopK;

    @TableField("rerank_score_threshold")
    private Double rerankScoreThreshold;

    @TableField("rerank_model")
    private String rerankModel;

    @TableField("rerank_fallback_count")
    private Integer rerankFallbackCount;

    @TableField("recall_at_k")
    private Double recallAtK;

    @TableField("precision_at_k")
    private Double precisionAtK;

    @TableField("mrr")
    private Double mrr;

    @TableField("ndcg_at_k")
    private Double ndcgAtK;

    @TableField("faithfulness")
    private Double faithfulness;

    @TableField("answer_relevancy")
    private Double answerRelevancy;

    @TableField("context_relevancy")
    private Double contextRelevancy;

    @TableField("context_recall")
    private Double contextRecall;

    @TableField("error_message")
    private String errorMessage;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @TableField("started_at")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime startedAt;

    @TableField("finished_at")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime finishedAt;

    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime updatedAt;
}
