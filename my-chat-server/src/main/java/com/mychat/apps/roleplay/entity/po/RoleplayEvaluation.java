package com.mychat.apps.roleplay.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonFormat;
import com.mychat.apps.roleplay.mapper.typehandler.JsonbStringTypeHandler;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 角色扮演会话级评估。 */
@TableName("roleplay_evaluation")
@Data
public class RoleplayEvaluation {

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("session_id")
    private String sessionId;

    @TableField("job_id")
    private String jobId;

    @TableField("status")
    private String status;

    @TableField("rubric_version")
    private String rubricVersion;

    @TableField(value = "rubric_snapshot", typeHandler = JsonbStringTypeHandler.class)
    private String rubricSnapshot;

    @TableField("overall_score")
    private BigDecimal overallScore;

    @TableField("overall_comment")
    private String overallComment;

    @TableField(value = "improvements", typeHandler = JsonbStringTypeHandler.class)
    private String improvements;

    @TableField(value = "flags", typeHandler = JsonbStringTypeHandler.class)
    private String flags;

    @TableField("transcript_digest")
    private String transcriptDigest;

    @TableField("model_name")
    private String modelName;

    @TableField("prompt_tokens")
    private Integer promptTokens;

    @TableField("completion_tokens")
    private Integer completionTokens;

    @TableField("error_message")
    private String errorMessage;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime createdAt;

    @TableField("finished_at")
    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss", timezone = "GMT+8")
    private LocalDateTime finishedAt;
}
