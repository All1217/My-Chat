-- 每单仅允许一条成交记录，作为并发结算的数据库兜底。
CREATE UNIQUE INDEX IF NOT EXISTS uk_paper_trade_fill_order
    ON paper_trade_fill (order_id);
