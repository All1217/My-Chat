package com.mychat.apps.papertrade.performance.entity.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 业绩设置视图。 */
@Data
public class PaperPerformanceSettingsVO {
    private String benchmarkSymbol;
    private String sampleCutoffDate;
    private BigDecimal riskFreeRate;
    private String updatedAt;
}
