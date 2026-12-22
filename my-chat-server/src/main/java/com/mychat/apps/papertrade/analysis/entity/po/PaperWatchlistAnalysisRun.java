package com.mychat.apps.papertrade.analysis.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 自选股低点分析一轮。 */
@TableName("paper_watchlist_analysis_run")
@Data
public class PaperWatchlistAnalysisRun {

    public static final String STATUS_PENDING = "PENDING";
    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_SUCCEEDED = "SUCCEEDED";
    public static final String STATUS_FAILED = "FAILED";

    public static final String TRIGGER_SCHEDULED = "SCHEDULED";
    public static final String TRIGGER_MANUAL = "MANUAL";

    @TableId(type = IdType.INPUT)
    private String id;

    @TableField("job_id")
    private String jobId;

    private String status;

    @TableField("trigger_type")
    private String triggerType;

    @TableField("trade_date")
    private LocalDate tradeDate;

    @TableField("analyzed_count")
    private Integer analyzedCount;

    @TableField("triggered_count")
    private Integer triggeredCount;

    @TableField("watch_count")
    private Integer watchCount;

    @TableField("email_status")
    private String emailStatus;

    @TableField("stats_json")
    private String statsJson;

    @TableField("error_message")
    private String errorMessage;

    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;

    @TableField("finished_at")
    private LocalDateTime finishedAt;
}
