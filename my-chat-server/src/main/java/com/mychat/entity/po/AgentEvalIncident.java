package com.mychat.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/** 失败事故台账：同指纹合并、状态机跟踪、可转回归用例。 */
@Data
@TableName(value = "agent_eval_incident", autoResultMap = true)
public class AgentEvalIncident {

    @TableId(type = IdType.INPUT)
    private String id;
    @TableField("run_id")
    private String runId;
    @TableField("last_run_id")
    private String lastRunId;
    private String scenario;
    @TableField("failure_code")
    private String failureCode;
    @TableField("root_cause_code")
    private String rootCauseCode;
    @TableField("root_cause_detail")
    private String rootCauseDetail;
    private String fingerprint;
    @TableField("parent_incident_id")
    private String parentIncidentId;
    @TableField("occurrence_count")
    private Integer occurrenceCount;
    @TableField("evidence_step_id")
    private String evidenceStepId;
    private String severity;
    private String status;
    @TableField("case_ref")
    private String caseRef;
    @TableField("fix_note")
    private String fixNote;
    @TableField("verified_by")
    private String verifiedBy;
    @TableField("verified_at")
    private LocalDateTime verifiedAt;
    @TableField("first_seen_at")
    private LocalDateTime firstSeenAt;
    @TableField("last_seen_at")
    private LocalDateTime lastSeenAt;
    @TableField("closed_at")
    private LocalDateTime closedAt;
    @TableField("created_at")
    private LocalDateTime createdAt;
    @TableField("updated_at")
    private LocalDateTime updatedAt;
}
