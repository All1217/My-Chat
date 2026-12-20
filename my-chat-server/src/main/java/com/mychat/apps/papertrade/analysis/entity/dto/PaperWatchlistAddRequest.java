package com.mychat.apps.papertrade.analysis.entity.dto;

import lombok.Data;

/** 新增自选股请求。 */
@Data
public class PaperWatchlistAddRequest {
    private String symbol;
}
