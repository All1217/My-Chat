package com.mychat.apps.papertrade.performance.entity.po;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

/** 模拟炒股业绩设置（单账户）。 */
@TableName("paper_performance_settings")
@Data
public class PaperPerformanceSettings {

    public static final String DEFAULT_ID = "default";
    public static final String DEFAULT_BENCHMARK = "SH:000300";
    public static final BigDecimal DEFAULT_RISK_FREE_RATE = new BigDecimal("0.02");

    @TableId(type = IdType.INPUT)
    private String accountId;
    private String benchmarkSymbol;
    private LocalDate sampleCutoffDate;
    private BigDecimal riskFreeRate;
    private LocalDateTime updatedAt;
}
