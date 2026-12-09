package com.mychat.apps.market.entity.vo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.Data;

import java.util.List;

/** 同步行情：基本信息 + 历史 K 线，不落库。 */
@Data
public class MarketQuoteVO {

    private String symbol;
    private String market;
    private String name;
    private String rangeKey;
    private Double lastPrice;
    private Double changePct;
    private Double high;
    private Double low;
    private Long volume;
    /** 最新一根成交额（元）。 */
    private Double amount;
    /** 最新一根换手率（%）。 */
    private Double turnoverRate;
    /** 回退源成交量单位：1=股，100=手；仅用于补算成交额，不对外暴露。 */
    @JsonIgnore
    private Integer volumeMultiplier = 1;
    private List<KlinePointVO> history;
}
