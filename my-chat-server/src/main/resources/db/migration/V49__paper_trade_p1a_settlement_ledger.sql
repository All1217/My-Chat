-- 模拟炒股 P1a：挂单结算字段 + 成交流水 + 现金账本 + 公司行为。
-- 只新增列/表，不改 V1–V48 已发布脚本。

SET search_path TO public;

ALTER TABLE paper_order
    ADD COLUMN IF NOT EXISTS earliest_trade_date DATE;
ALTER TABLE paper_order
    ADD COLUMN IF NOT EXISTS trade_date DATE;
ALTER TABLE paper_order
    ADD COLUMN IF NOT EXISTS filled_qty INTEGER;
ALTER TABLE paper_order
    ADD COLUMN IF NOT EXISTS reference_price NUMERIC(18, 4);

COMMENT ON COLUMN paper_order.earliest_trade_date IS '允许成交的最早交易日（开盘前为当天，盘中/盘后为下一交易日）';
COMMENT ON COLUMN paper_order.trade_date IS '实际成交交易日';
COMMENT ON COLUMN paper_order.filled_qty IS '实际成交数量（成交量占比可能缩量）';
COMMENT ON COLUMN paper_order.reference_price IS '下单时的参考价，用于结算时价格笼子校验';

UPDATE paper_order
SET filled_qty = qty,
    trade_date = created_at::date,
    earliest_trade_date = created_at::date
WHERE status = 'FILLED'
  AND filled_qty IS NULL;

CREATE INDEX IF NOT EXISTS idx_paper_order_pending_settle
    ON paper_order (status, earliest_trade_date, created_at)
    WHERE status = 'PENDING';

CREATE TABLE IF NOT EXISTS paper_trade_fill
(
    id           VARCHAR(64) PRIMARY KEY,
    order_id     VARCHAR(64)   NOT NULL,
    account_id   VARCHAR(64)   NOT NULL,
    side         VARCHAR(8)    NOT NULL,
    symbol       VARCHAR(32)   NOT NULL,
    market       VARCHAR(8)    NOT NULL,
    trade_date   DATE          NOT NULL,
    qty          INTEGER       NOT NULL,
    open_price   NUMERIC(18, 4),
    fill_price   NUMERIC(18, 4) NOT NULL,
    slippage_bps NUMERIC(10, 2),
    commission   NUMERIC(18, 4) NOT NULL DEFAULT 0,
    stamp_duty   NUMERIC(18, 4) NOT NULL DEFAULT 0,
    transfer_fee NUMERIC(18, 4) NOT NULL DEFAULT 0,
    total_fee    NUMERIC(18, 4) NOT NULL DEFAULT 0,
    realized_pnl NUMERIC(18, 4),
    created_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_paper_trade_fill_account_created
    ON paper_trade_fill (account_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_paper_trade_fill_order
    ON paper_trade_fill (order_id);
COMMENT ON TABLE paper_trade_fill IS '模拟炒股逐笔成交记录';

CREATE TABLE IF NOT EXISTS paper_cash_ledger
(
    id            VARCHAR(64) PRIMARY KEY,
    account_id    VARCHAR(64) NOT NULL,
    biz_type      VARCHAR(32) NOT NULL,
    amount        NUMERIC(18, 4) NOT NULL,
    balance_after NUMERIC(18, 4) NOT NULL,
    ref_type      VARCHAR(32),
    ref_id        VARCHAR(64),
    symbol        VARCHAR(32),
    memo          VARCHAR(500),
    created_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_paper_cash_ledger_account_created
    ON paper_cash_ledger (account_id, created_at DESC);
COMMENT ON TABLE paper_cash_ledger IS '模拟炒股资金流水（带变动后余额）';

CREATE TABLE IF NOT EXISTS paper_corporate_action
(
    id                 VARCHAR(64) PRIMARY KEY,
    symbol             VARCHAR(32) NOT NULL,
    market             VARCHAR(8)  NOT NULL,
    ex_date            DATE        NOT NULL,
    type               VARCHAR(32) NOT NULL,
    cash_per_share     NUMERIC(18, 6),
    tax_rate           NUMERIC(10, 6) NOT NULL DEFAULT 0,
    shares_per_share   NUMERIC(18, 6),
    split_ratio        NUMERIC(18, 6),
    rights_ratio       NUMERIC(18, 6),
    subscription_price NUMERIC(18, 4),
    note               VARCHAR(500),
    created_at         TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at         TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_paper_corporate_action_ex_date
    ON paper_corporate_action (ex_date, symbol);
COMMENT ON TABLE paper_corporate_action IS '模拟炒股公司行为事件（分红/送转/拆股/配股）';

CREATE TABLE IF NOT EXISTS paper_corporate_action_apply
(
    id           VARCHAR(64) PRIMARY KEY,
    event_id     VARCHAR(64) NOT NULL,
    account_id   VARCHAR(64) NOT NULL,
    symbol       VARCHAR(32) NOT NULL,
    status       VARCHAR(32) NOT NULL,
    details_json TEXT,
    created_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_paper_corporate_action_apply UNIQUE (event_id, account_id)
);
COMMENT ON TABLE paper_corporate_action_apply IS '公司行为应用记录；每账户每事件只应用一次';
