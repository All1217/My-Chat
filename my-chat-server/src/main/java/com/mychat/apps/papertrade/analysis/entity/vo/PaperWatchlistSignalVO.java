package com.mychat.apps.papertrade.analysis.entity.vo;

import com.mychat.apps.papertrade.analysis.PaperDipSignalEvaluator;
import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 单只自选股的低点信号视图。 */
@Data
public class PaperWatchlistSignalVO {
    private String symbol;
    private String name;
    private String tradeDate;
    private Double closePrice;
    private Integer score;
    private Boolean triggered;
    private Boolean watch;
    private Boolean dataOk;
    private String dataNote;
    private String emailStatus;
    private List<PaperDipSignalEvaluator.DipLayer> layers = new ArrayList<>();
}
