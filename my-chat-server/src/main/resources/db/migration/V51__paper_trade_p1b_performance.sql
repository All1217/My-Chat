-- 模拟炒股 P1b-1：业绩设置、每日净值快照、阶段总结指标列。

SET search_path TO public;

CREATE TABLE IF NOT EXISTS paper_performance_settings
(
    account_id         VARCHAR(64) PRIMARY KEY,
    benchmark_symbol   VARCHAR(32) NOT NULL DEFAULT 'SH:000300',
    sample_cutoff_date DATE,
    risk_free_rate     NUMERIC(10, 6) NOT NULL DEFAULT 0.02,
    updated_at         TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
COMMENT ON TABLE paper_performance_settings IS '模拟炒股业绩评估设置（单账户）';
COMMENT ON COLUMN paper_performance_settings.benchmark_symbol IS '业绩基准代码，默认沪深300指数';
COMMENT ON COLUMN paper_performance_settings.sample_cutoff_date IS '样本切线：<= 为样本内，> 为样本外';
COMMENT ON COLUMN paper_performance_settings.risk_free_rate IS '年化无风险利率，夏普计算用';

INSERT INTO paper_performance_settings (account_id, benchmark_symbol, risk_free_rate)
VALUES ('default', 'SH:000300', 0.02)
ON CONFLICT (account_id) DO NOTHING;

CREATE TABLE IF NOT EXISTS paper_equity_snapshot
(
    id               VARCHAR(64) PRIMARY KEY,
    account_id       VARCHAR(64)   NOT NULL,
    snapshot_date    DATE          NOT NULL,
    stage_started_at TIMESTAMP     NOT NULL,
    cash             NUMERIC(18, 4) NOT NULL,
    market_value     NUMERIC(18, 4) NOT NULL,
    equity           NUMERIC(18, 4) NOT NULL,
    benchmark_symbol VARCHAR(32),
    benchmark_close  NUMERIC(18, 4),
    created_at       TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at       TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_paper_equity_snapshot_stage_date
    ON paper_equity_snapshot (account_id, snapshot_date, stage_started_at);
CREATE INDEX IF NOT EXISTS idx_paper_equity_snapshot_stage
    ON paper_equity_snapshot (account_id, stage_started_at, snapshot_date);
COMMENT ON TABLE paper_equity_snapshot IS '模拟炒股每日净值快照（按阶段边界隔离）';
COMMENT ON COLUMN paper_equity_snapshot.snapshot_date IS '快照对应的基准交易日';
COMMENT ON COLUMN paper_equity_snapshot.stage_started_at IS '所属阶段开始时间，重置后旧阶段快照保留';

ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS twr NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS benchmark_symbol VARCHAR(32);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS benchmark_return NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS excess_return NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS sharpe NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS volatility NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS turnover_rate NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS cost_ratio NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS total_traded_notional NUMERIC(18, 4);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS snapshot_count INTEGER;
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS sample_cutoff_date DATE;
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS in_sample_twr NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS in_sample_benchmark_return NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS in_sample_excess_return NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS in_sample_sharpe NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS in_sample_max_drawdown NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS out_sample_twr NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS out_sample_benchmark_return NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS out_sample_excess_return NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS out_sample_sharpe NUMERIC(18, 6);
ALTER TABLE paper_stage_summary
    ADD COLUMN IF NOT EXISTS out_sample_max_drawdown NUMERIC(18, 6);
