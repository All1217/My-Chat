package com.mychat.apps.papertrade.corporate.entity.vo;

import lombok.Data;

import java.math.BigDecimal;

/** 公司行为事件视图。 */
@Data
public class PaperCorporateActionVO {
    private String id;
    private String symbol;
    private String market;
    private String exDate;
    private String type;
    private BigDecimal cashPerShare;
    private BigDecimal taxRate;
    private BigDecimal sharesPerShare;
    private BigDecimal splitRatio;
    private BigDecimal rightsRatio;
    private BigDecimal subscriptionPrice;
    private String note;
    private Boolean applied;
    private String createdAt;
}
