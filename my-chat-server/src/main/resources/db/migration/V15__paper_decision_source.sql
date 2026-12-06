-- 交易决策来源：AI 决策 / 规则出场 / 历史数据。
-- 仅新增列与索引，不改已有结构；旧代码忽略该列也能正常运行。
ALTER TABLE paper_ai_decision
    ADD COLUMN source VARCHAR(16) NOT NULL DEFAULT 'LEGACY';

COMMENT ON COLUMN paper_ai_decision.source IS '决策来源：AI / EXIT_SCAN / MANUAL / LEGACY';

CREATE INDEX idx_paper_ai_decision_run_source
    ON paper_ai_decision (run_id, source);
