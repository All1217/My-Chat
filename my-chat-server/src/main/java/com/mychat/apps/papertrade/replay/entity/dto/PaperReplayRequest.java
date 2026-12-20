package com.mychat.apps.papertrade.replay.entity.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/** 历史回放提交请求。 */
@Data
public class PaperReplayRequest {
    private String name;
    private List<String> symbols;
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate startDate;
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate endDate;
    private BigDecimal initialCash;
    private List<PaperReplayVariantRequest> variants;
}
