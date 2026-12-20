package com.mychat.apps.papertrade.ledger.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 资金流水行。 */
@TableName("paper_cash_ledger")
@Data
public class PaperCashLedger {

    @TableId(type = IdType.INPUT)
    private String id;
    private String accountId;
    private String bizType;
    private BigDecimal amount;
    private BigDecimal balanceAfter;
    private String refType;
    private String refId;
    private String symbol;
    private String memo;
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
