-- 模拟炒股 P1b-2：确定性规则策略历史回放沙箱（独立于实时账本）。

SET search_path TO public;

CREATE TABLE IF NOT EXISTS paper_replay_run
(
    id                 VARCHAR(64) PRIMARY KEY,
    name               VARCHAR(120),
    status             VARCHAR(16)  NOT NULL,
    symbols_json       TEXT         NOT NULL,
    benchmark_symbol   VARCHAR(32)  NOT NULL,
    start_date         DATE         NOT NULL,
    end_date           DATE         NOT NULL,
    initial_cash       NUMERIC(18, 4) NOT NULL,
    sample_cutoff_date DATE,
    job_id             VARCHAR(64),
    error_message      VARCHAR(1000),
    created_at         TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    finished_at        TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_paper_replay_run_created
    ON paper_replay_run (created_at DESC);
-- 同一时间只允许一个 PENDING/RUNNING 回放；非活动行用 id 保证唯一。
CREATE UNIQUE INDEX IF NOT EXISTS uk_paper_replay_run_active
    ON paper_replay_run ((CASE WHEN status IN ('PENDING', 'RUNNING') THEN 'ACTIVE' ELSE id END));
COMMENT ON TABLE paper_replay_run IS '模拟炒股历史回放运行（不连接实时账户）';

CREATE TABLE IF NOT EXISTS paper_replay_variant
(
    id                          VARCHAR(64) PRIMARY KEY,
    run_id                      VARCHAR(64) NOT NULL,
    label                       VARCHAR(60) NOT NULL,
    params_json                 TEXT        NOT NULL,
    final_equity                NUMERIC(18, 4),
    twr                         NUMERIC(18, 6),
    benchmark_return            NUMERIC(18, 6),
    excess_return               NUMERIC(18, 6),
    sharpe                      NUMERIC(18, 6),
    volatility                  NUMERIC(18, 6),
    max_drawdown                NUMERIC(18, 6),
    turnover_rate               NUMERIC(18, 6),
    cost_ratio                  NUMERIC(18, 6),
    total_fee                   NUMERIC(18, 4),
    total_traded_notional       NUMERIC(18, 4),
    snapshot_count              INTEGER,
    round_trip_count            INTEGER,
    win_rate                    NUMERIC(18, 6),
    payoff_ratio                NUMERIC(18, 6),
    avg_hold_days               NUMERIC(18, 2),
    in_sample_twr               NUMERIC(18, 6),
    in_sample_benchmark_return  NUMERIC(18, 6),
    in_sample_excess_return     NUMERIC(18, 6),
    in_sample_sharpe            NUMERIC(18, 6),
    in_sample_max_drawdown      NUMERIC(18, 6),
    out_sample_twr              NUMERIC(18, 6),
    out_sample_benchmark_return NUMERIC(18, 6),
    out_sample_excess_return    NUMERIC(18, 6),
    out_sample_sharpe           NUMERIC(18, 6),
    out_sample_max_drawdown     NUMERIC(18, 6),
    created_at                  TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_paper_replay_variant_run
    ON paper_replay_variant (run_id);
COMMENT ON TABLE paper_replay_variant IS '回放参数组与指标结果';

CREATE TABLE IF NOT EXISTS paper_replay_snapshot
(
    id              VARCHAR(64) PRIMARY KEY,
    run_id          VARCHAR(64) NOT NULL,
    variant_id      VARCHAR(64) NOT NULL,
    trade_date      DATE        NOT NULL,
    cash            NUMERIC(18, 4) NOT NULL,
    market_value    NUMERIC(18, 4) NOT NULL,
    equity          NUMERIC(18, 4) NOT NULL,
    benchmark_close NUMERIC(18, 4),
    equity_index    NUMERIC(18, 4),
    benchmark_index NUMERIC(18, 4),
    drawdown        NUMERIC(18, 6),
    in_sample       BOOLEAN,
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE UNIQUE INDEX IF NOT EXISTS uk_paper_replay_snapshot_variant_date
    ON paper_replay_snapshot (variant_id, trade_date);
CREATE INDEX IF NOT EXISTS idx_paper_replay_snapshot_run
    ON paper_replay_snapshot (run_id);
COMMENT ON TABLE paper_replay_snapshot IS '回放每日收盘净值快照';

CREATE TABLE IF NOT EXISTS paper_replay_fill
(
    id           VARCHAR(64) PRIMARY KEY,
    run_id       VARCHAR(64) NOT NULL,
    variant_id   VARCHAR(64) NOT NULL,
    trade_date   DATE        NOT NULL,
    side         VARCHAR(8)  NOT NULL,
    symbol       VARCHAR(32) NOT NULL,
    qty          INTEGER     NOT NULL,
    open_price   NUMERIC(18, 4),
    fill_price   NUMERIC(18, 4) NOT NULL,
    commission   NUMERIC(18, 4) NOT NULL DEFAULT 0,
    stamp_duty   NUMERIC(18, 4) NOT NULL DEFAULT 0,
    transfer_fee NUMERIC(18, 4) NOT NULL DEFAULT 0,
    total_fee    NUMERIC(18, 4) NOT NULL DEFAULT 0,
    realized_pnl NUMERIC(18, 4),
    exit_reason  VARCHAR(32),
    created_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_paper_replay_fill_variant_date
    ON paper_replay_fill (variant_id, trade_date);
COMMENT ON TABLE paper_replay_fill IS '回放逐笔成交（不影响实时账本）';
