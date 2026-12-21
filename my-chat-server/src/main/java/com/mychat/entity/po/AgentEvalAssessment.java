package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.mychat.mapper.typehandler.JsonbListTypeHandler;
import com.mychat.mapper.typehandler.JsonbMapTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** 统一评估结论台账：机评结论 + 人工复核列；人工复核不改机评字段。 */
@Data
@TableName(value = "agent_eval_assessment", autoResultMap = true)
public class AgentEvalAssessment {

    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("definition_id")
    private String definitionId;
    private String family;
    private String scenario;
    @TableField("subject_type")
    private String subjectType;
    @TableField("subject_id")
    private String subjectId;
    @TableField("run_id")
    private String runId;
    @TableField("business_ref")
    private String businessRef;
    @TableField("eval_kind")
    private String evalKind;
    @TableField("trigger_type")
    private String triggerType;
    @TableField("evaluator_type")
    private String evaluatorType;
    @TableField("evaluator_model")
    private String evaluatorModel;
    @TableField("rubric_version")
    private String rubricVersion;
    @TableField("prompt_hash")
    private String promptHash;
    private BigDecimal temperature;
    private String verdict;
    private BigDecimal score;
    @TableField("normalized_score")
    private BigDecimal normalizedScore;
    @TableField(value = "dimensions", typeHandler = JsonbListTypeHandler.class)
    private List<Object> dimensions;
    @TableField(value = "evidence", typeHandler = JsonbListTypeHandler.class)
    private List<Object> evidence;
    @TableField(value = "flags", typeHandler = JsonbListTypeHandler.class)
    private List<Object> flags;
    @TableField(value = "attributes", typeHandler = JsonbMapTypeHandler.class)
    private Map<String, Object> attributes;
    private BigDecimal confidence;
    @TableField("manual_review_required")
    private Boolean manualReviewRequired;
    @TableField("review_status")
    private String reviewStatus;
    @TableField("human_verdict")
    private String humanVerdict;
    @TableField("human_score")
    private BigDecimal humanScore;
    @TableField("human_note")
    private String humanNote;
    @TableField("reviewed_by")
    private String reviewedBy;
    @TableField("reviewed_at")
    private LocalDateTime reviewedAt;
    @TableField("sample_reason")
    private String sampleReason;
    @TableField("skip_reason")
    private String skipReason;
    @TableField("incident_id")
    private String incidentId;
    private Integer tokens;
    @TableField("elapsed_ms")
    private Long elapsedMs;
    @TableField("error_message")
    private String errorMessage;
    @TableField("source_type")
    private String sourceType;
    @TableField("source_id")
    private String sourceId;
    @TableField("occurred_at")
    private LocalDateTime occurredAt;
    @TableField("created_at")
    private LocalDateTime createdAt;
    @TableField("finished_at")
    private LocalDateTime finishedAt;
}
