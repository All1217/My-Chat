package com.mychat.apps.papertrade.replay.entity.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 回放成交视图。 */
@Data
public class PaperReplayFillVO {
    private String id;
    private String tradeDate;
    private String side;
    private String symbol;
    private Integer qty;
    private BigDecimal openPrice;
    private BigDecimal fillPrice;
    private BigDecimal commission;
    private BigDecimal stampDuty;
    private BigDecimal transferFee;
    private BigDecimal totalFee;
    private BigDecimal realizedPnl;
    private String exitReason;
}
