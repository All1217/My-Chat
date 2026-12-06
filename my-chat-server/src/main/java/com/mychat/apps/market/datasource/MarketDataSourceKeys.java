package com.mychat.apps.market.datasource;

import java.util.List;

/** 数据源 key、类型与默认行定义。 */
public final class MarketDataSourceKeys {

    public static final String EASTMONEY = "EASTMONEY";
    public static final String TENCENT = "TENCENT";
    public static final String SINA = "SINA";
    public static final String ETF_PREMIUM_EASTMONEY = "ETF_PREMIUM_EASTMONEY";

    public static final String KIND_QUOTE = "QUOTE";
    public static final String KIND_ETF_PREMIUM = "ETF_PREMIUM";

    public static final List<String> QUOTE_KEYS = List.of(EASTMONEY, TENCENT, SINA);
    public static final List<String> ALL_KEYS = List.of(
            EASTMONEY, TENCENT, SINA, ETF_PREMIUM_EASTMONEY);

    public static final List<SourceDefinition> DEFAULTS = List.of(
            new SourceDefinition(EASTMONEY, KIND_QUOTE, "东方财富", 1),
            new SourceDefinition(TENCENT, KIND_QUOTE, "腾讯", 2),
            new SourceDefinition(SINA, KIND_QUOTE, "新浪", 3),
            new SourceDefinition(ETF_PREMIUM_EASTMONEY, KIND_ETF_PREMIUM, "东方财富 ETF 溢价", 1));

    private MarketDataSourceKeys() {
    }

    /** 默认行定义。 */
    public record SourceDefinition(String sourceKey, String kind, String label, int sortOrder) {
    }
}
