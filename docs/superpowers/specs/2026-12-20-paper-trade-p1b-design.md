# 模拟炒股 P1b-1 设计规格：业绩指标、每日净值与样本切线

- 日期：2026-12-20
- 状态：已确认设计，待实施
- 范围：P1b-1。P1b-2（确定性规则策略历史回放与参数对照）下一轮。

## 1. 目标

在 P1a 的可信成交与逐笔账本之上，补齐可复核的业绩评估闭环：

1. 每日净值快照（现金、持仓市值、权益、基准收盘）；
2. 基准对比、时间加权收益、夏普、最大回撤、波动率、换手率、成本占比；
3. 全局样本切线：`<= cutoff` 为样本内，`> cutoff` 为样本外；
4. 阶段总结持久化指标，评估员上下文使用指标；
5. 业绩分析页展示 KPI、净值曲线、样本对比与每日快照。

成功标准：任一已完成交易日可幂等生成/更新快照；当前阶段与阶段总结使用同一套指标；设置样本切线后能同时看到样本内/外指标；旧有交易安全与账本能力不回退。

## 2. 已确认决策

- 本轮只做指标与样本分段，不做历史回放沙箱/LLM 历史重跑。
- 样本内/外按全局日期切线划分，跨切线阶段自动拆两段。
- 基准默认 `SH:000300`（沪深300指数），可在业绩设置修改。
- 不重写账本/持仓模型，不升级依赖，沿用 `test` 分支。
- 快照从上线后开始积累，不回溯重算旧阶段曲线；旧阶段指标为空。

## 3. 数据模型（V51）

### 3.1 `paper_performance_settings`

`account_id` 主键、`benchmark_symbol`（默认 `SH:000300`）、`sample_cutoff_date`（可空）、`risk_free_rate`（默认 0.02）、`updated_at`；迁移时插入 `default` 行。

### 3.2 `paper_equity_snapshot`

字段：`id`、`account_id`、`snapshot_date`、`stage_started_at`、`cash`、`market_value`、`equity`、`benchmark_symbol`、`benchmark_close`、`created_at`、`updated_at`。

唯一索引 `(account_id, snapshot_date, stage_started_at)`；旧阶段快照在手动重置后保留，按 `stage_started_at` 隔离。

### 3.3 `paper_stage_summary` 指标列

- 整体：`twr`、`benchmark_symbol`、`benchmark_return`、`excess_return`、`sharpe`、`volatility`、`turnover_rate`、`cost_ratio`、`total_traded_notional`、`snapshot_count`、`sample_cutoff_date`
- 样本内：`in_sample_twr`、`in_sample_benchmark_return`、`in_sample_excess_return`、`in_sample_sharpe`、`in_sample_max_drawdown`
- 样本外：`out_sample_twr`、`out_sample_benchmark_return`、`out_sample_excess_return`、`out_sample_sharpe`、`out_sample_max_drawdown`
- 有快照时 `max_drawdown` 使用快照序列计算值。

## 4. 指标口径

- 比率保留 6 位小数、`HALF_UP`；数据不足返回 `null`。
- 日收益：`equity_t / equity_{t-1} - 1`；样本内首日基准为 `startCash`；样本外基准为切线前最后快照权益（无则 `startCash`）。
- TWR：`Π(1 + r_t) - 1`；阶段内假设无出入金。
- 基准收益：`lastClose / baseClose - 1`；`baseClose` 取阶段起始日或之前最近收盘，缺失取区间第一根。
- 超额收益：TWR − 基准收益。
- 波动率：日收益样本标准差（`n-1`）× √252；收益数 < 2 返回 null。
- 夏普：`(日收益均值 - riskFreeRate/252) / 样本标准差 × √252`；< 2 个收益或标准差 0 返回 null。
- 最大回撤：从起始权益开始按快照序列取 `max((peak - equity) / peak)`，正数。
- 换手率：成交 `Σ(qty × fillPrice)` ÷ 平均权益；平均权益为 `[起始权益] + 区间快照权益` 的均值。
- 成本占比：成交 `Σ(totalFee)` ÷ 平均权益。
- 样本切线：`snapshotDate <= cutoff` 样本内，`> cutoff` 样本外；未设切线时整体视为样本内、样本外为 null。
- 基准行情失败时账户侧指标照常输出，基准字段与曲线为 null。

## 5. 快照与报告

- `PaperPerformanceCalculator` 纯计算，不依赖 Spring/网络。
- `PaperPerformanceSettingsService`：读取/保存设置，校验基准代码、无风险利率 `[0,1]`。
- `PaperPerformanceService.refreshSnapshot()`：账户行锁；基准最新日 K 日期作为快照日；`snapshotDate >= stageStartDate`；若为今天则须过 15:05；持仓行情完整；按唯一键 upsert。
- `PaperPerformanceService.report()`：当前阶段快照 + 阶段成交；基准按阶段长度选择 1M/6M/1Y/3Y/5Y；输出整体、样本内/外指标与序列；无快照返回空结果。
- 手动重置保留快照与业绩设置；注销阶段训练删除快照；`PaperSqlExportService` 允许导出快照表。
- 定时任务：`PaperScheduleManager` 增加工作日 `15:20` 净值快照 job（晚于 15:15 挂单结算），快照前内部再先执行一次结算；周末补最近交易日，工作日基准日 K 陈旧则跳过。
- 基准代码暂只支持 A 股指数/ETF；阶段成交统计覆盖阶段内全部成交，避免快照缺失时漏掉费用/换手。

## 6. API 与前端

`PaperPerformanceController`，前缀 `/ai/apps/paper-trade/performance`：

- `GET /`：当前阶段报告
- `POST /snapshot`：刷新最新已完成交易日快照
- `GET /settings`、`PUT /settings`：业绩设置

前端新增“业绩分析”路由与菜单：KPI、账户/基准净值指数折线图、样本内/外对比、每日快照表、刷新净值按钮；账户设置新增业绩设置面板；阶段总结历史列展示新指标。

## 7. 阶段总结与评估员

- `PaperStageService.insertSummary` 先尝试刷新快照，再写整体/样本内/外指标；`maxDrawdown` 优先取报告值；兜底总结文案含指标。
- `PaperTradeEvaluatorService.buildContext` 增加紧凑 `performance` 对象；prompt 要求区分行情与策略能力。
- `PaperTradeAdminService` 手工编辑阶段总结不覆盖新指标；wipe 清快照。

## 8. 测试与验收

- 计算器：TWR、超额、回撤、波动/夏普边界、换手/成本、样本切线边界。
- 设置：默认值、基准校验、无风险利率范围、cutoff 清空。
- 快照/报告：日期守卫、幂等 upsert、行情不完整、基准失败降级、无快照、样本拆分、阶段隔离、成交统计。
- 集成：阶段总结指标、render、评估员上下文、wipe、全量后端测试与前端构建。
- 验收：重启后刷新快照 -> 业绩页出 KPI/曲线；设置切线后出样本内/外；评估员总结含指标；文档清理已落地条目。
