package com.mychat.apps.papertrade.performance.entity.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 当前阶段业绩报告。 */
@Data
public class PaperPerformanceReportVO {
    private String startedAt;
    private BigDecimal startCash;
    private BigDecimal endEquity;
    private String lastSnapshotDate;
    private Integer snapshotCount;
    private String benchmarkSymbol;
    private String sampleCutoffDate;
    private BigDecimal riskFreeRate;
    private PerformanceMetricsVO metrics;
    private PerformanceMetricsVO inSample;
    private PerformanceMetricsVO outSample;
    private List<PaperPerformancePointVO> series = new ArrayList<>();
    private String generatedAt;
}
