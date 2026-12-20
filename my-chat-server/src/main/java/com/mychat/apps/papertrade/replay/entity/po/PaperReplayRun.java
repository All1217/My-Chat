package com.mychat.apps.papertrade.replay.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 历史回放运行。 */
@TableName("paper_replay_run")
@Data
public class PaperReplayRun {
    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_SUCCEEDED = "SUCCEEDED";
    public static final String STATUS_FAILED = "FAILED";

    @TableId(type = IdType.INPUT)
    private String id;
    private String name;
    private String status;
    private String symbolsJson;
    private String benchmarkSymbol;
    private LocalDate startDate;
    private LocalDate endDate;
    private BigDecimal initialCash;
    private LocalDate sampleCutoffDate;
    private String jobId;
    private String errorMessage;
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    private LocalDateTime finishedAt;
}
