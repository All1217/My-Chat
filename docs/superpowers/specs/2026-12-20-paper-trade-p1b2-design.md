# 模拟炒股 P1b-2 设计规格：确定性规则回放与回合统计

- 日期：2026-12-20
- 状态：已实现
- 范围：P1 收尾。确定性均线交叉回放沙箱、参数对照、FIFO 回合统计。

## 目标

1. 在独立沙箱中按已收盘日 K 回放均线交叉规则，复用 P1a 的滑点/价差、日高低夹取、成交量占比、整手、费用和 T+1 模型；
2. 一次运行支持 2–4 组参数对照，输出与 P1b-1 同口径的业绩指标和样本内/外拆分；
3. 阶段总结的胜率、盈亏比、平均持有天数改为 FIFO 完整买卖回合口径；
4. 回放结果独立落库，不影响实时账户、订单、持仓、流水与净值快照。

## 数据模型（V52）

- `paper_replay_run`：运行元信息、状态、标的、基准、区间、初始资金、样本切线、job_id、错误信息。
- `paper_replay_variant`：参数组、整体指标、样本内/外指标、回合统计。
- `paper_replay_snapshot`：参数组每日收盘快照（现金、市值、权益、基准收盘、指数、回撤、样本标记）。
- `paper_replay_fill`：参数组成交明细。

`PaperTradeAdminService.wipeTraining` 删除四张回放表；手动重置不动回放数据。

## 回放规则

- 策略：短均线上穿长均线买入；下穿、止盈、止损、最长持有卖出；每个标的只持一笔，不加仓。
- 参数：`shortMa`、`longMa`、`maxPositions`、`positionPct`、`takeProfitPct`、`stopLossPct`、`maxHoldBars`、`cooldownBars`；默认 5/20、最多 2 只、单票预算 50%、止盈 8%、止损 5%、最长 20 交易日、冷却 3 交易日。
- 执行：收盘生成信号，下一有效交易日开盘执行；先卖后买、按代码升序；卖出 T+1；卖出后按全局交易日冷却。
- 成交：`PaperTradePricing` 开盘价 + 滑点/价差并夹取高低价；成交量占比缩量；A 股买入整手；`PaperFeeCalculator` 费用；含费用现金不足逐手缩量，不足 100 股放弃。
- 数据：仅 A 股/ETF；统一抓 3Y 前复权日 K；只使用已收盘日 K（今天需过 15:05）；最多 10 个标的、3 年区间；基准取业绩设置（默认 `SH:000300`）。
- 停牌：执行日无 K 保留挂单到下一有效交易日；有 K 但 `volume=0` 丢弃挂单且当日不产生新信号。
- 指标：复用 `PaperPerformanceCalculator`；样本拆分复用全局样本切线口径；回合统计复用 `PaperRoundTripCalculator`。

## 回合统计

- 每只标的 FIFO 买入批次（总成本含买入费用）；每次卖出成交按 FIFO 匹配，分摊卖出费用；
- 每笔卖出成交记 1 个完整回合；胜率 = 盈利回合/总回合；盈亏比 = 平均盈利/平均亏损绝对值；持有天数 = 最早匹配买入日到卖出日的工作日数；
- 阶段总结有成交时用回合计结果，无成交（旧阶段）回退原订单统计。

## 服务与 API

- 异步任务 `paper_trade_replay`；同一时间只允许 1 个 PENDING/RUNNING 回放；结果由 `PaperReplayStore` 独立事务原子落库，网络抓取不在长事务内。
- `POST /ai/apps/paper-trade/replays`、`GET /replays`、`GET /replays/{id}`、`GET /replays/{id}/variants/{variantId}`、`DELETE /replays/{id}`。
- `app.paper-trade.replay-enabled` 开关（默认 true）；紧急可设 `APP_PAPER_TRADE_REPLAY_ENABLED=false` 关闭。
- 前端“策略回放”页：参数对比表单、运行历史、对比表、曲线、成交明细；历史阶段列改为回合口径。

## 验收

- 引擎单测覆盖次日开盘、止盈、缩量、停牌、样本拆分、无未来函数与非法参数；
- 服务测试覆盖提交校验、禁用开关、失败落库、成功委派、删除级联；全量后端测试与前端构建通过；
- 生产回放冒烟不改变实时账本行数；阶段总结回合统计正确。
