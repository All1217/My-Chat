-- 行情 / ETF 溢价数据源配置（全平台共用）。
-- 默认顺序由 MarketDataSourceSeedRunner 写入，不在迁移脚本里塞业务种子。
CREATE TABLE market_data_source_settings (
    source_key  VARCHAR(32) PRIMARY KEY,
    kind        VARCHAR(16) NOT NULL,
    label       VARCHAR(64) NOT NULL,
    enabled     BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order  INT NOT NULL DEFAULT 100,
    built_in    BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at  TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE market_data_source_settings IS '行情/ETF溢价数据源配置（全平台共用）';
COMMENT ON COLUMN market_data_source_settings.source_key IS 'EASTMONEY / TENCENT / SINA / ETF_PREMIUM_EASTMONEY';
COMMENT ON COLUMN market_data_source_settings.kind IS 'QUOTE / ETF_PREMIUM';
COMMENT ON COLUMN market_data_source_settings.enabled IS '是否参与行情回退';
COMMENT ON COLUMN market_data_source_settings.sort_order IS '同类型内优先级，越小越先';
