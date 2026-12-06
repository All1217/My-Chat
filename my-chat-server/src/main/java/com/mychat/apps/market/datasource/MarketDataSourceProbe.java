package com.mychat.apps.market.datasource;

/** 数据源探测结果；ok=false 时由控制器转成普通结果而不是 500。 */
public record MarketDataSourceProbe(boolean ok, long latencyMs, String message) {

    /** 成功。 */
    public static MarketDataSourceProbe ok(long latencyMs, String message) {
        return new MarketDataSourceProbe(true, latencyMs, message);
    }

    /** 失败。 */
    public static MarketDataSourceProbe fail(long latencyMs, String message) {
        return new MarketDataSourceProbe(false, latencyMs,
                message == null || message.isBlank() ? "测试失败" : message);
    }
}
