package com.mychat.apps.papertrade.schedule.entity.dto;

import lombok.Data;

/** 更新定时任务配置。 */
@Data
public class PaperScheduleRequest {
    private Boolean researchEnabled;
    private String researchCron;
    private Boolean traderEnabled;
    private String traderCron;
    private String zoneId;
    /** 是否纳入自选。 */
    private Boolean includeWatchlist;

    /** 是否启用工具检索。 */
    private Boolean researchToolSearchEnabled;

    private Boolean cleanupEnabled;
    private String cleanupCron;
    private Boolean analystEnabled;
    private String analystCron;
    /** 价值等级=2 滞留天数。 */
    private Integer warehouseTier2RetainDays;

    private Boolean evaluatorEnabled;
    private String evaluatorCron;
    private String evaluatorEmail;

    /** 是否启用自选股低点分析定时。 */
    private Boolean analysisEnabled;
    /** 自选股低点分析 cron。 */
    private String analysisCron;
    /** 低点分析触发层数 2–4，默认 3。 */
    private Integer analysisMinScore;
    /** 是否发送 2/4 观察摘要邮件。 */
    private Boolean analysisWatchEmailEnabled;
}
