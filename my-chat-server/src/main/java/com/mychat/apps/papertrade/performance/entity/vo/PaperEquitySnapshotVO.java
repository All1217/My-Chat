package com.mychat.apps.papertrade.performance.entity.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 每日净值快照视图。 */
@Data
public class PaperEquitySnapshotVO {
    private String id;
    private String snapshotDate;
    private String stageStartedAt;
    private BigDecimal cash;
    private BigDecimal marketValue;
    private BigDecimal equity;
    private String benchmarkSymbol;
    private BigDecimal benchmarkClose;
    private String updatedAt;
}
