package com.mychat.apps.papertrade.performance.entity.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 业绩设置保存请求。 */
@Data
public class PaperPerformanceSettingsRequest {
    private String benchmarkSymbol;
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate sampleCutoffDate;
    private BigDecimal riskFreeRate;
}
