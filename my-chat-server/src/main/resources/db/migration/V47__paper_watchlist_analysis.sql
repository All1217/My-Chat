-- 模拟炒股“股市分析”：自选股 + 无 AI 的四层低点分析 + 邮件提醒 + 定时配置。
-- 只新增表和列，不改 V1–V46 已发布脚本。

SET search_path TO public;

ALTER TABLE paper_schedule_settings
    ADD COLUMN IF NOT EXISTS analysis_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE paper_schedule_settings
    ADD COLUMN IF NOT EXISTS analysis_cron VARCHAR(100) NOT NULL DEFAULT '0 0 9 * * MON-FRI';

COMMENT ON COLUMN paper_schedule_settings.analysis_enabled IS '是否启用自选股低点分析定时';
COMMENT ON COLUMN paper_schedule_settings.analysis_cron IS '低点分析 Spring cron（6 域），默认工作日 09:00';

CREATE TABLE IF NOT EXISTS paper_watchlist
(
    symbol     VARCHAR(32) PRIMARY KEY,
    name       VARCHAR(100) NOT NULL,
    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
COMMENT ON TABLE paper_watchlist IS '模拟炒股股市分析自选股';
COMMENT ON COLUMN paper_watchlist.symbol IS '规范化代码，如 600519 / 510300';
COMMENT ON COLUMN paper_watchlist.name IS '证券简称';
COMMENT ON COLUMN paper_watchlist.created_at IS '加入自选时间';

CREATE TABLE IF NOT EXISTS paper_watchlist_analysis_run
(
    id              VARCHAR(64) PRIMARY KEY,
    job_id          VARCHAR(64),
    status          VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    trigger_type    VARCHAR(20) NOT NULL,
    trade_date      DATE,
    analyzed_count  INTEGER     NOT NULL DEFAULT 0,
    triggered_count INTEGER     NOT NULL DEFAULT 0,
    email_status    VARCHAR(20),
    stats_json      TEXT,
    error_message   TEXT,
    created_at      TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    finished_at     TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_paper_watchlist_analysis_run_created
    ON paper_watchlist_analysis_run (created_at DESC);
COMMENT ON TABLE paper_watchlist_analysis_run IS '自选股低点分析一轮（无 AI）';
COMMENT ON COLUMN paper_watchlist_analysis_run.trigger_type IS 'SCHEDULED / MANUAL';
COMMENT ON COLUMN paper_watchlist_analysis_run.trade_date IS '本轮最新已收盘交易日';
COMMENT ON COLUMN paper_watchlist_analysis_run.stats_json IS '逐票错误与运行摘要 JSON';

CREATE TABLE IF NOT EXISTS paper_watchlist_signal
(
    id           VARCHAR(64) PRIMARY KEY,
    symbol       VARCHAR(32) NOT NULL,
    name         VARCHAR(100) NOT NULL,
    trade_date   DATE        NOT NULL,
    close_price  NUMERIC(18, 4),
    score        INTEGER     NOT NULL DEFAULT 0,
    layers_json  TEXT        NOT NULL DEFAULT '[]',
    triggered    BOOLEAN     NOT NULL DEFAULT FALSE,
    data_ok      BOOLEAN     NOT NULL DEFAULT FALSE,
    data_note    VARCHAR(500),
    email_status VARCHAR(20),
    created_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    updated_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_paper_watchlist_signal_symbol_date UNIQUE (symbol, trade_date)
);
CREATE INDEX IF NOT EXISTS idx_paper_watchlist_signal_date
    ON paper_watchlist_signal (trade_date DESC);
COMMENT ON TABLE paper_watchlist_signal IS '自选股低点分层信号（同标的同交易日唯一）';
COMMENT ON COLUMN paper_watchlist_signal.score IS '四层条件通过数 0-4';
COMMENT ON COLUMN paper_watchlist_signal.layers_json IS '四层指标明细、阈值与实际值 JSON';
COMMENT ON COLUMN paper_watchlist_signal.triggered IS '是否达到 3/4 触发邮件提醒';
COMMENT ON COLUMN paper_watchlist_signal.data_ok IS '数据是否完整可用；false 时不触发';
COMMENT ON COLUMN paper_watchlist_signal.email_status IS 'SENT / SKIPPED / FAILED / null';
