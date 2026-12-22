-- 自选股低点分析：触发层数可配置 + 2/4 观察摘要。

SET search_path TO public;

ALTER TABLE paper_schedule_settings
    ADD COLUMN IF NOT EXISTS analysis_min_score INTEGER NOT NULL DEFAULT 3;
ALTER TABLE paper_schedule_settings
    ADD COLUMN IF NOT EXISTS analysis_watch_email_enabled BOOLEAN NOT NULL DEFAULT TRUE;

ALTER TABLE paper_watchlist_signal
    ADD COLUMN IF NOT EXISTS watch BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE paper_watchlist_analysis_run
    ADD COLUMN IF NOT EXISTS watch_count INTEGER NOT NULL DEFAULT 0;

COMMENT ON COLUMN paper_schedule_settings.analysis_min_score IS '低点分析触发层数 2–4，默认 3（4 层等权）';
COMMENT ON COLUMN paper_schedule_settings.analysis_watch_email_enabled IS '是否发送 2/4 观察摘要邮件（无强触发时）';
COMMENT ON COLUMN paper_watchlist_signal.watch IS '是否进入 2/4 观察名单（未达到触发层数）';
COMMENT ON COLUMN paper_watchlist_analysis_run.watch_count IS '本轮观察名单数量';
