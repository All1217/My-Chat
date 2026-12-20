# 模拟炒股 P1a 设计规格：可信成交与逐笔账本

- 日期：2026-12-20
- 状态：已确认设计，待实施
- 范围：P1a。P1b（绩效指标、历史回放）与 P2（核心/卫星仓、批次做 T）不在本轮。

## 1. 背景与目标

P0 已解决账本并发、幂等、T+1、平台风控、价格笼子与盘后执行守卫，但模拟盘仍是“看到收盘价再按收盘价成交”，且缺少公司行为、完整费用拆分和逐笔流水。

P1a 的目标是让模拟成交具备可复核的可信度：

1. 订单在下一交易日开盘成交，不再使用决策时已知的收盘价；
2. 计入滑点、价差、日 K 高低价约束和成交量占比；
3. 打开盘前/盘中/盘后下单，统一挂单到目标交易日开盘结算；
4. 支持分红、送转、拆股、配股四类公司行为；
5. 佣金/印花税/过户费拆分完整，买入费用计入持仓成本；
6. 建立成交流水、现金流水和公司行为应用记录，供后续 P1b 指标与回放使用。

成功标准：订单从提交到成交/拒绝全程可追溯；任意成交都能在成交表、现金账本、持仓和订单间逐笔对上；同一公司行为不会重复应用；旧 P0 安全能力不回退。

## 2. 已确认决策

| 主题 | 决策 |
|---|---|
| 成交口径 | 下一交易日开盘价 + 滑点/价差；不引入分钟 K/区间 VWAP |
| 成交量限制 | 超过成交量占比上限时自动缩量成交，剩余不挂 |
| 公司行为来源 | 事件表 + 管理 API/账户设置页录入，不依赖外部公司行为接口 |
| 费用范围 | A 股/ETF 完整费用；美股沿用现有佣金规则 |
| 账本结构 | 保留 `paper_position` 聚合持仓；新增成交流水、现金流水、公司行为表；不做批次级复式账本 |
| 目标交易日 | 开盘前提交 → 当天开盘；开盘后/盘后提交 → 下一交易日开盘；节假日按实际日 K 顺延 |
| 预扣资金/持仓 | 不在下单时预扣；结算时按 FIFO 顺序校验并成交或拒单 |

## 3. 订单生命周期

### 3.1 状态

`paper_order.status` 扩展为：

- `PENDING`：已提交，等待目标交易日开盘数据
- `FILLED`：已成交
- `REJECTED`：拒单
- `CANCELLED`：用户取消待成交订单

`paper_order` 新增字段：

- `earliest_trade_date DATE`：允许成交的最早交易日
- `trade_date DATE`：实际成交日
- `filled_qty INTEGER`：实际成交数量
- `status` 默认仍保持兼容，新下单写 `PENDING`

历史已成交订单回填：`filled_qty=qty`、`trade_date=created_at::date`、`earliest_trade_date=created_at::date`。

### 3.2 目标日计算

按标的所属市场时区：

- A 股/ETF：`Asia/Shanghai`，开盘时间 `09:30`
- 美股：`America/New_York`，开盘时间 `09:30`

下单时间早于当地开盘时间 → `earliest_trade_date = 当地当天`；否则 → 当地当天之后的下一个自然日（由日 K 实际交易日决定，不维护节假日表）。

### 3.3 提交阶段

`POST /ai/apps/paper-trade/orders` 与 AI 决策下单都走同一提交路径：

1. 账户行锁 + 幂等键检查；
2. 基础参数校验（代码、方向、数量、A 股整手）；
3. 计算 `earliest_trade_date`；
4. 写入 `PENDING` 订单；
5. AI 决策写入新状态 `ORDERED`，记录 `orderId`；手工单无决策。

提交阶段不做盘后时段/陈旧行情拦截（P0 的“仅盘后下单”守卫在 P1a 被“下一交易日开盘结算”模型替代）。停牌、休市、价格失效在结算阶段处理。

### 3.4 结算阶段

新增 `PaperOrderSettlementService`，无 LLM。调度每 15 分钟扫描一次 PENDING 订单（工作日/全天均可，无待结算订单时快速返回），同时提供手动触发接口。

单个订单结算流程：

1. 读取账户行锁；若订单已非 PENDING，跳过（幂等）。
2. 按 `created_at` FIFO 处理同一账户的待结算订单。
3. 取该标的最新日 K（`fetchFresh`），找出 `date >= earliest_trade_date` 的第一根日 K。
   - 找不到：保持 PENDING（数据未出/尚未到交易日）。
   - 该日 K `volume == 0`：拒单 `SUSPENDED`。
   - 开盘价/最高/最低/成交量缺失或非法：拒单 `QUOTE_UNAVAILABLE`。
4. 应用除权日 `<= trade_date` 且尚未应用的公司行为（见第 6 节）。
5. 计算成交价、可成交数量、费用。
6. AI 订单（`source=AI` 且有 `referencePrice`）用实际成交价与参考价比较，偏离超过 `priceCollarPct`（默认 2%）→ 拒单 `PRICE_COLLAR`。
7. 检查：
   - 买入：现金足够按实际成交额+费用扣款；
   - 卖出：按 `trade_date` 计算可卖数量足够；
   - 不足 → 拒单，写 REJECTED，不产生成交/流水。
8. 成交：
   - 写 `paper_trade_fill`；
   - 写现金流水；
   - 更新持仓（成本含买入费用、当日锁定数量、批量调整公司行为）；
   - 订单写 `FILLED`、`filled_qty`、`trade_date`、成交价、费用、已实现盈亏；
   - AI 决策 `ORDERED → EXECUTED/REJECTED`，成交后回写价值等级（买入→0，清仓卖出→2）。
9. 若因现金/可卖不足、停牌、行情非法、价格笼子拒单，订单写 `REJECTED`，决策写 `REJECTED`；待结算订单继续 FIFO 处理后续订单，不中止整轮。

### 3.5 取消

新增 `POST /ai/apps/paper-trade/orders/{id}/cancel`：

- 仅允许 `PENDING` 订单，账户行锁内原子改为 `CANCELLED`；
- 关联 AI 决策改为 `SKIPPED`，`skipReason=USER_CANCELLED`；
- 已成交/已拒绝订单返回 400。

## 4. 成交价格、滑点与成交量

新增配置（`app.paper-trade`）：

- `slippageBps` 默认 `5`
- `spreadBps` 默认 `2`
- `maxVolumeParticipationPct` 默认 `0.01`（1%）

成交价：

- 买入：`open × (1 + (slippageBps + spreadBps/2) / 10000)`
- 卖出：`open × (1 - (slippageBps + spreadBps/2) / 10000)`
- 结果四舍五入到 4 位小数，并夹取到当日 `[low, high]`。

可成交量估算：

- 若当日 `amount > 0` 且 `close > 0`：`tradableShares ≈ amount / close`
- 否则：`tradableShares = volume × max(1, volumeMultiplier)`
- `maxQty = floor(tradableShares × maxVolumeParticipationPct)`
- 实际成交数量 = `min(order.qty, maxQty)`；A 股买入向下取整到 100 股，不足 100 股拒单 `VOLUME_LIMIT`；卖出缩量规则保持与现有整手校验一致。
- 缩量成交时订单 `qty` 保留原始委托数量，`filled_qty` 写实际成交数量。

## 5. 完整费用与成本

### 5.1 费用规则

- A 股（非 ETF）：
  - 佣金：`max(成交额 × commissionRate, minCommission)`，买卖双向；
  - 过户费：`成交额 × transferFeeRate`，买卖双向；
  - 印花税：仅卖出，`成交额 × stampDutyRate`。
- ETF：
  - 佣金：同上；
  - 过户费、印花税：0。
- 美股：
  - 佣金：`max(成交额 × commissionRate, minCommission)`，不收取过户费/印花税。

新增 `transferFeeRate` 默认 `0.00001`。

### 5.2 成本与盈亏

- 买入后 `avg_cost = (原成本×原数量 + 成交额 + 买入总费用) / 新数量`，保留 4 位小数。
- 卖出 `realized_pnl = (成交价 - 卖出前 avg_cost) × 成交数量 - 卖出总费用`。
- 现金流水中的交易金额与费用分开记录，便于后续成本占比统计。

## 6. 公司行为

### 6.1 事件模型

`paper_corporate_action`：

- `id`、`symbol`、`market`
- `ex_date DATE` 除权除息日
- `type`：`CASH_DIVIDEND` / `STOCK_DIVIDEND` / `SPLIT` / `RIGHTS`
- `cash_per_share NUMERIC`：每股现金分红（税前）
- `tax_rate NUMERIC`：现金分红税率，默认 0
- `shares_per_share NUMERIC`：每股送转股数（如 0.2 表示每 10 股送 2 股）
- `split_ratio NUMERIC`：拆股比例（新数量/旧数量，如 2 表示 1 拆 2）
- `rights_ratio NUMERIC`：每股配股权数量
- `subscription_price NUMERIC`：配股价
- `note`、`created_at`、`updated_at`

`paper_corporate_action_apply`：记录 `event_id + account_id` 应用结果，唯一约束防止重复应用；`details_json` 保存本次处理的数量、现金、跳过原因。

### 6.2 应用规则

- 仅对除权日之前已经持有（`opened_at::date <= ex_date`）的持仓生效；`ex_date > today` 不提前应用。
- 事件在 `ex_date` 当天开盘结算前先应用：
  - `CASH_DIVIDEND`：现金增加 `qty × cash_per_share × (1 - tax_rate)`，写现金流水 `DIVIDEND`；股数/成本不变。
  - `STOCK_DIVIDEND`：`newQty = qty + round(qty × shares_per_share)`；总成本不变，`avg_cost = 原成本×原数量/newQty`；锁定数量同比例缩放。
  - `SPLIT`：`newQty = round(qty × split_ratio)`；总成本不变，`avg_cost` 反向缩放；锁定数量同比例缩放。
  - `RIGHTS`：`rightsQty = floor(qty × rights_ratio)`；若现金足够支付 `rightsQty × subscription_price`（含费用简化按成交额），扣现金并加仓、重算均价；不足则跳过并在 `details_json` 记录 `INSUFFICIENT_CASH`。
- 应用后写 `paper_corporate_action_apply`；未持仓也记录 `NO_POSITION`，避免以后补记。

### 6.3 管理与触发

- API：`GET/POST/DELETE /ai/apps/paper-trade/corporate-actions`。
- 账户设置页新增“公司行为”面板：列出事件、新增事件、删除未应用事件。
- 结算任务每次运行先应用所有到期事件（`ex_date <= today`），再处理 PENDING 订单。
- 手动结算接口同样先应用到期事件。

## 7. 数据库迁移 V49

新增 `V49__paper_trade_p1a_settlement_ledger.sql`：

- `paper_order` 增加 `earliest_trade_date`、`trade_date`、`filled_qty`，并回填历史订单；
- 新建 `paper_trade_fill`；
- 新建 `paper_cash_ledger`；
- 新建 `paper_corporate_action`；
- 新建 `paper_corporate_action_apply`，唯一约束 `(event_id, account_id)`；
- 必要索引：订单 `(status, earliest_trade_date, created_at)`、流水 `(account_id, created_at)`、公司行为 `(ex_date, applied)` 等。

不删除/不改动 V48 已发布约束。

## 8. 接口与前端

### 8.1 API

- 既有订单接口：提交后返回 `PENDING`；订单查询返回 `filledQty/tradeDate/earliestTradeDate`。
- `POST /ai/apps/paper-trade/orders/{id}/cancel`
- `POST /ai/apps/paper-trade/orders/settle`：手动触发结算，返回本轮处理统计。
- `GET /ai/apps/paper-trade/fills?limit=`
- `GET /ai/apps/paper-trade/cash-ledger?limit=`
- `GET/POST/DELETE /ai/apps/paper-trade/corporate-actions`
- AI 决策状态 `ORDERED` 纳入 VO/前端状态标签。

### 8.2 前端

- 持仓页：
  - 下单提示改为“订单在下一交易日开盘按开盘价+滑点成交；盘前/盘中/盘后均可提交”；
  - 订单表显示待成交/已成交/已取消、委托数量、实际成交量、成交日、拒绝原因；
  - 待成交订单显示取消按钮。
- 历史页：增加“成交流水”“现金流水”只读表格。
- 账户设置：增加公司行为管理面板。
- 决策状态文案增加 `ORDERED = 已下单待成交`。

## 9. 错误处理与边界

- 节假日/周末：目标日无日 K 则保持 PENDING；下一交易日有日 K 后按该日开盘成交。
- 停牌：目标日日 K `volume=0` → `SUSPENDED` 拒单；若长期无 K 则保持 PENDING。
- 旧 PENDING 订单跨多日：每轮结算只处理到当前最新日 K。若因数据源延迟拿不到目标日 K，继续等待；超过 30 个自然日仍未结算可在后续运维中清理（本轮不自动过期）。
- 结算并发：账户行锁 + 订单状态条件更新（`PENDING → FILLED/REJECTED/CANCELLED`）保证同一订单只处理一次；幂等键继续生效。
- 现金/持仓不预扣：结算 FIFO 校验，失败只拒单不产生部分副作用。
- 公司行为重复提交/重复运行：`paper_corporate_action_apply` 唯一约束保证幂等。
- 现有 P0 守卫 `PaperTradingSessionGuard` 不再拦截订单提交；保留用于行情新鲜度/结算校验的复用能力，结算使用新鲜日 K 判断目标日。

## 10. 测试与验收

### 10.1 单元/集成测试

- 目标日：开盘前当天、开盘后次日、周末/节假日顺延。
- 结算：开盘价+滑点/价差、high/low 夹取、成交量缩量、A 股整手、停牌/无行情/现金不足/可卖不足拒单、重复结算幂等。
- 费用：A 股佣金+最低佣金+过户费+印花税；ETF 无印花/过户；美股仅佣金；买卖费用拆分、成本含买入费用、盈亏扣卖出费用。
- 账本：每笔成交产生 fill + 现金流水 + 持仓变化，余额快照正确。
- 公司行为：四类事件各一例；重复运行不重复应用；除权日未到不应用；配股现金不足跳过；分红税后入账。
- 订单：PENDING 状态下可取消；取消后决策 SKIPPED；AI 决策 ORDERED → EXECUTED/REJECTED。
- 回归：P0 的幂等、T+1、价格笼子（在结算前参考价校验仍需保留）、平台风控参数、时段/行情守卫相关测试更新后全部通过。

### 10.2 验收标准

1. 下单不再立即按当日收盘成交；目标交易日开盘前提交按当天开盘，盘中/盘后按下一交易日开盘。
2. 成交价包含滑点/价差并夹取在当日高低价之间，成交量超限自动缩量。
3. 成交后可在订单、成交流水、现金流水、持仓四处对上数量、价格、费用。
4. 公司行为按除权日应用且只应用一次，分红/送转/拆股/配股结果可复核。
5. 旧 P0 安全测试与全量后端测试、前端构建通过。

## 11. 非目标

- P1b 绩效指标（基准、时间加权收益、夏普、回撤、换手、成本占比）与历史回放/样本外验证；
- 分钟 K/区间 VWAP 成交；
- P2 核心仓/卫星仓、批次级做 T；
- 真实券商接口与生产数据。
