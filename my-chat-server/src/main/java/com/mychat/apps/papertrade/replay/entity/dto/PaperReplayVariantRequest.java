package com.mychat.apps.papertrade.replay.entity.dto;

import lombok.Data;

import java.math.BigDecimal;

/** 回放单组参数请求。 */
@Data
public class PaperReplayVariantRequest {
    private String label;
    private Integer shortMa;
    private Integer longMa;
    private Integer maxPositions;
    private BigDecimal positionPct;
    private BigDecimal takeProfitPct;
    private BigDecimal stopLossPct;
    private Integer maxHoldBars;
    private Integer cooldownBars;
}
