package com.mychat.apps.papertrade.replay.entity.vo;

import lombok.Data;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 回放运行视图。 */
@Data
public class PaperReplayRunVO {
    private String id;
    private String name;
    private String status;
    private List<String> symbols = new ArrayList<>();
    private String benchmarkSymbol;
    private String startDate;
    private String endDate;
    private BigDecimal initialCash;
    private String sampleCutoffDate;
    private String jobId;
    private String errorMessage;
    private String createdAt;
    private String finishedAt;
    private List<PaperReplayVariantVO> variants = new ArrayList<>();
}
