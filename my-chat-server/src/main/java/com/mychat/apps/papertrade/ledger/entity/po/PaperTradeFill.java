package com.mychat.apps.papertrade.ledger.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 逐笔成交记录。 */
@TableName("paper_trade_fill")
@Data
public class PaperTradeFill {

    @TableId(type = IdType.INPUT)
    private String id;
    private String orderId;
    private String accountId;
    private String side;
    private String symbol;
    private String market;
    private LocalDate tradeDate;
    private Integer qty;
    @TableField("open_price")
    private BigDecimal openPrice;
    @TableField("fill_price")
    private BigDecimal fillPrice;
    @TableField("slippage_bps")
    private BigDecimal slippageBps;
    private BigDecimal commission;
    @TableField("stamp_duty")
    private BigDecimal stampDuty;
    @TableField("transfer_fee")
    private BigDecimal transferFee;
    @TableField("total_fee")
    private BigDecimal totalFee;
    @TableField("realized_pnl")
    private BigDecimal realizedPnl;
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
