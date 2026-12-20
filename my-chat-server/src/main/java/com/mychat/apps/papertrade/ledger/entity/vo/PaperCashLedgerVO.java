package com.mychat.apps.papertrade.ledger.entity.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 资金流水视图。 */
@Data
public class PaperCashLedgerVO {
    private String id;
    private String bizType;
    private BigDecimal amount;
    private BigDecimal balanceAfter;
    private String refType;
    private String refId;
    private String symbol;
    private String memo;
    private String createdAt;
}
