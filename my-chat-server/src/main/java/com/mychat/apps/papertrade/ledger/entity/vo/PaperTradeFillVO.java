package com.mychat.apps.papertrade.ledger.entity.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 逐笔成交视图。 */
@Data
public class PaperTradeFillVO {
    private String id;
    private String orderId;
    private String side;
    private String symbol;
    private String market;
    private String tradeDate;
    private Integer qty;
    private BigDecimal openPrice;
    private BigDecimal fillPrice;
    private BigDecimal slippageBps;
    private BigDecimal commission;
    private BigDecimal stampDuty;
    private BigDecimal transferFee;
    private BigDecimal totalFee;
    private BigDecimal realizedPnl;
    private String createdAt;
}
