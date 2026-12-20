package com.mychat.apps.papertrade.replay.entity.vo;

import com.mychat.apps.papertrade.performance.entity.vo.PerformanceMetricsVO;
import lombok.Data;

import java.math.BigDecimal;

/** 回放参数组结果摘要。 */
@Data
public class PaperReplayVariantVO {
    private String id;
    private String label;
    private PaperReplayParams params;
    private BigDecimal finalEquity;
    private PerformanceMetricsVO metrics;
    private Integer roundTripCount;
    private BigDecimal winRate;
    private BigDecimal payoffRatio;
    private BigDecimal avgHoldDays;
    private PerformanceMetricsVO inSample;
    private PerformanceMetricsVO outSample;
}
