package com.mychat.apps.papertrade.performance.entity.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 一组业绩指标（整体或样本内/外区间）。 */
@Data
public class PerformanceMetricsVO {
    private BigDecimal twr;
    private BigDecimal benchmarkReturn;
    private BigDecimal excessReturn;
    private BigDecimal sharpe;
    private BigDecimal volatility;
    private BigDecimal maxDrawdown;
    private BigDecimal turnoverRate;
    private BigDecimal costRatio;
    private BigDecimal totalFee;
    private BigDecimal totalTradedNotional;
    private Integer snapshotCount;
}
