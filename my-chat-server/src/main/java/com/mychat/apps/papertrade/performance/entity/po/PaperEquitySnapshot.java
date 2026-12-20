package com.mychat.apps.papertrade.performance.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 每日净值快照。 */
@TableName("paper_equity_snapshot")
@Data
public class PaperEquitySnapshot {

    @TableId(type = IdType.INPUT)
    private String id;
    private String accountId;
    private LocalDate snapshotDate;
    private LocalDateTime stageStartedAt;
    private BigDecimal cash;
    private BigDecimal marketValue;
    private BigDecimal equity;
    private String benchmarkSymbol;
    private BigDecimal benchmarkClose;
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
    @TableField(value = "updated_at", fill = FieldFill.INSERT_UPDATE)
    private LocalDateTime updatedAt;
}
