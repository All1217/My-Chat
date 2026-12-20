package com.mychat.apps.papertrade.corporate.entity.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDate;

/** 新增公司行为事件请求。 */
@Data
public class PaperCorporateActionRequest {
    private String symbol;
    @JsonFormat(pattern = "yyyy-MM-dd")
    private LocalDate exDate;
    private String type;
    private BigDecimal cashPerShare;
    private BigDecimal taxRate;
    private BigDecimal sharesPerShare;
    private BigDecimal splitRatio;
    private BigDecimal rightsRatio;
    private BigDecimal subscriptionPrice;
    private String note;
}
