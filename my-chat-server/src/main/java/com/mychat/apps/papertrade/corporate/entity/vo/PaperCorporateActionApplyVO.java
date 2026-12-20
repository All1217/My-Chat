package com.mychat.apps.papertrade.corporate.entity.vo;

import lombok.Data;

/** 公司行为应用记录视图。 */
@Data
public class PaperCorporateActionApplyVO {
    private String id;
    private String eventId;
    private String accountId;
    private String symbol;
    private String status;
    private String detailsJson;
    private String createdAt;
}
