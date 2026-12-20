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

/** 回放每日收盘净值快照。 */
@TableName("paper_replay_snapshot")
@Data
public class PaperReplaySnapshot {
    @TableId(type = IdType.INPUT)
    private String id;
    private String runId;
    private String variantId;
    private LocalDate tradeDate;
    private BigDecimal cash;
    private BigDecimal marketValue;
    private BigDecimal equity;
    private BigDecimal benchmarkClose;
    private BigDecimal equityIndex;
    private BigDecimal benchmarkIndex;
    private BigDecimal drawdown;
    private Boolean inSample;
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
