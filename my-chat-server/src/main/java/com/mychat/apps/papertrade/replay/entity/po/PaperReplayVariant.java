package com.mychat.apps.papertrade.replay.entity.po;

import com.baomidou.mybatisplus.annotation.FieldFill;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 回放参数组与指标结果。 */
@TableName("paper_replay_variant")
@Data
public class PaperReplayVariant {
    @TableId(type = IdType.INPUT)
    private String id;
    private String runId;
    private String label;
    private String paramsJson;
    private BigDecimal finalEquity;
    private BigDecimal twr;
    private BigDecimal benchmarkReturn;
    private BigDecimal excessReturn;
    private BigDecimal sharpe;
    private BigDecimal volatility;
    private BigDecimal maxDrawdown;
    private BigDecimal turnoverRate;
    private BigDecimal costRatio;
    private BigDecimal totalFee;
    private BigDecimal totalTradedNotional;
    private Integer snapshotCount;
    private Integer roundTripCount;
    private BigDecimal winRate;
    private BigDecimal payoffRatio;
    private BigDecimal avgHoldDays;
    private BigDecimal inSampleTwr;
    private BigDecimal inSampleBenchmarkReturn;
    private BigDecimal inSampleExcessReturn;
    private BigDecimal inSampleSharpe;
    private BigDecimal inSampleMaxDrawdown;
    private BigDecimal outSampleTwr;
    private BigDecimal outSampleBenchmarkReturn;
    private BigDecimal outSampleExcessReturn;
    private BigDecimal outSampleSharpe;
    private BigDecimal outSampleMaxDrawdown;
    @TableField(value = "created_at", fill = FieldFill.INSERT)
    private LocalDateTime createdAt;
}
