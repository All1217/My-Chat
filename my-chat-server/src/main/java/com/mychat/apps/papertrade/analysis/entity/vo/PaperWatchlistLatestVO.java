package com.mychat.apps.papertrade.analysis.entity.vo;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/** 最近一次成功分析结果与当前自选列表。 */
@Data
public class PaperWatchlistLatestVO {
    private List<PaperWatchlistItemVO> watchlist = new ArrayList<>();
    private List<PaperWatchlistSignalVO> signals = new ArrayList<>();
    private PaperWatchlistAnalysisRunVO latestRun;
}
