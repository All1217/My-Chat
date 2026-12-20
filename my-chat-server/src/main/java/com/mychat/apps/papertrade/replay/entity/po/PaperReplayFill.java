package com.mychat.apps.papertrade.replay.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 回放逐笔成交。 */
@TableName("paper_replay_fill")
@Data
public class PaperReplayFill {
    @TableId(type = IdType.INPUT)
    private String id;
    private String runId;
    private String variantId;
    private LocalDate tradeDate;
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
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
