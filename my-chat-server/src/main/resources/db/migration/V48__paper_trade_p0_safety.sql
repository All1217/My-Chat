-- 模拟炒股 P0：订单幂等键 + 持仓 T+1 锁定口径。
-- 只新增列与回填，不改 V1–V47 已发布脚本。

SET search_path TO public;

ALTER TABLE paper_order
    ADD COLUMN IF NOT EXISTS idempotency_key VARCHAR(128);
COMMENT ON COLUMN paper_order.idempotency_key IS '决策执行幂等键；AI/规则退出订单使用 decision:<id>，手工单为空';
CREATE UNIQUE INDEX IF NOT EXISTS uk_paper_order_idempotency_key
    ON paper_order (idempotency_key)
    WHERE idempotency_key IS NOT NULL;

ALTER TABLE paper_position
    ADD COLUMN IF NOT EXISTS locked_qty INTEGER NOT NULL DEFAULT 0;
ALTER TABLE paper_position
    ADD COLUMN IF NOT EXISTS locked_buy_date DATE;
COMMENT ON COLUMN paper_position.locked_qty IS '当日买入锁定数量，次日自动失效';
COMMENT ON COLUMN paper_position.locked_buy_date IS '锁定数量对应的买入日期';
COMMENT ON COLUMN paper_position.available_qty IS '已废弃：仅兼容旧数据，可卖数量由 qty/locked_qty/locked_buy_date 实时计算';

-- 旧数据：由 qty - available_qty 推导当日锁定；旧日期的锁定在读取时自动失效。
UPDATE paper_position
SET locked_qty = GREATEST(qty - COALESCE(available_qty, 0), 0),
    locked_buy_date = CASE
        WHEN qty > COALESCE(available_qty, 0) THEN opened_at::date
        ELSE NULL
    END
WHERE locked_qty = 0
  AND qty > COALESCE(available_qty, 0);
