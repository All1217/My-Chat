package com.mychat.apps.papertrade.analysis.entity.vo;

import lombok.Data;

/** 自选股视图。 */
@Data
public class PaperWatchlistItemVO {
    private String symbol;
    private String name;
    private String createdAt;
}
