package com.mychat.apps.papertrade.performance.entity.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 业绩净值曲线上的一个点。 */
@Data
public class PaperPerformancePointVO {
    private String date;
    private BigDecimal cash;
    private BigDecimal marketValue;
    private BigDecimal equity;
    private BigDecimal benchmarkClose;
    private BigDecimal equityIndex;
    private BigDecimal benchmarkIndex;
    private BigDecimal drawdown;
    private Boolean inSample;
}
