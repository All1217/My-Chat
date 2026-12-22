package com.mychat.apps.papertrade.analysis.entity.vo;

import lombok.Data;

/** 自选股低点分析轮次视图。 */
@Data
public class PaperWatchlistAnalysisRunVO {
    private String id;
    private String jobId;
    private String status;
    private String triggerType;
    private String tradeDate;
    private Integer analyzedCount;
    private Integer triggeredCount;
    private Integer watchCount;
    private String emailStatus;
    private String statsJson;
    private String errorMessage;
    private String createdAt;
    private String finishedAt;
}
