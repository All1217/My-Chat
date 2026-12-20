# 模拟炒股 P1a 可信成交与逐笔账本 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 将模拟炒股从“盘后收盘价即时成交”升级为“下一交易日开盘价 + 滑点/价差 + 成交量约束结算”，补齐公司行为、完整费用拆分、成交流水与现金流水。

**Architecture:** 订单提交改为 `PENDING`，由日终结算任务按目标交易日日 K 开盘价在账户行锁内 FIFO 结算；保留 `paper_position` 聚合持仓，新增 `paper_trade_fill`、`paper_cash_ledger`、`paper_corporate_action(_apply)`。成交价计算、费用计算、公司行为应用分别拆成独立组件，便于 P1b 指标与回放复用。

**Tech Stack:** Java 25、Spring Boot 4.2、MyBatis-Plus、PostgreSQL/Flyway、Vue 3/TypeScript/Element Plus。

**Spec:** `docs/superpowers/specs/2026-12-20-paper-trade-p1a-design.md`

## Global Constraints

- 在本地 `test` 分支实施，不动 `main`。
- 不升级依赖，不改密钥与生产配置；不连接生产数据库。
- 每个类、每个方法前写简短中文注释；方法体达到 30 行及以上时按步骤加中文注释。
- 源码与文档统一 UTF-8。
- 新迁移号从 V49 开始，不修改 V1–V48 已发布脚本。
- P1a 不包含 P1b 指标/历史回放，不包含 P2 批次做 T。

## Review Focus

- 同一订单被并发结算/取消时只能产生一个终态，不得产生双 fill 或双现金流水。
- 多笔 PENDING 买单清算时，后续订单因前序成交导致现金不足必须被拒单且不产生部分副作用。
- 目标日日 K 缺失/停牌/节假日时订单保持 PENDING 或被明确拒单，不得用旧日 K 成交。
- 公司行为与持仓变更/卖出并发时只能应用一次，且除权日后新开仓不得享受历史公司行为。
- 卖出时按 `trade_date` 而非结算执行日计算 T+1 可卖数量；买入费用与卖出费用必须同口径计入成本/盈亏。

---

### Task 1: V49 数据模型与只读查询

**Files:**
- Create: `my-chat-server/src/main/resources/db/migration/V49__paper_trade_p1a_settlement_ledger.sql`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/entity/po/PaperTradeFill.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/entity/po/PaperCashLedger.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/mapper/PaperTradeFillMapper.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/mapper/PaperCashLedgerMapper.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate/entity/po/PaperCorporateAction.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate/entity/po/PaperCorporateActionApply.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate/mapper/PaperCorporateActionMapper.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate/mapper/PaperCorporateActionApplyMapper.java`
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/entity/po/PaperOrder.java`
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/PaperTradeProperties.java`

**Interfaces:**
- Produces:
  - `PaperOrder.STATUS_PENDING/STATUS_FILLED/STATUS_REJECTED/STATUS_CANCELLED`
  - `PaperOrder.earliestTradeDate/tradeDate/filledQty`
  - `PaperTradeFill`、`PaperCashLedger`、`PaperCorporateAction`、`PaperCorporateActionApply` 实体与 BaseMapper
  - `PaperTradeProperties.slippageBps=5/spreadBps=2/maxVolumeParticipationPct=0.01/transferFeeRate=0.00001`

- [ ] **Step 1: 编写 V49 迁移**

新增列与回填：`paper_order.earliest_trade_date/trade_date/filled_qty`（历史 FILLED 回填 `filled_qty=qty`、`trade_date=created_at::date`）；创建 `paper_trade_fill`、`paper_cash_ledger`、`paper_corporate_action`、`paper_corporate_action_apply`（唯一 `event_id+account_id`）；建状态/日期与账户流水索引。

- [ ] **Step 2: 新增实体与 Mapper**

字段严格按规格第 7 节；金额使用 `BigDecimal`，日期使用 `LocalDate`，时间使用 `LocalDateTime`；`PaperOrder` 增加三个字段。

- [ ] **Step 3: 补充配置**

在 `PaperTradeProperties` 增加四个属性并在 `application.yaml` 写明默认值，不修改既有 P0 配置。

- [ ] **Step 4: 验证编译**

运行：`cd my-chat-server && .\mvnw.cmd -q -DskipTests compile`
预期：退出码 0。

- [ ] **Step 5: Commit**

```bash
git add my-chat-server/src/main/resources/db/migration/V49__paper_trade_p1a_settlement_ledger.sql my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate my-chat-server/src/main/java/com/mychat/apps/papertrade/PaperTradeProperties.java my-chat-server/src/main/resources/application.yaml
git commit -m "feat(papertrade): 新增 P1a 结算与流水表结构"
```

---

### Task 2: 价格、成交量与费用计算器

**Files:**
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/PaperTradePricing.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/PaperFeeCalculator.java`
- Create: `my-chat-server/src/test/java/com/mychat/apps/papertrade/ledger/PaperTradePricingTest.java`
- Create: `my-chat-server/src/test/java/com/mychat/apps/papertrade/ledger/PaperFeeCalculatorTest.java`

**Interfaces:**
- Produces:
  - `PaperTradePricing.executionPrice(BigDecimal open, BigDecimal high, BigDecimal low, String side, double slippageBps, double spreadBps) -> BigDecimal`
  - `PaperTradePricing.tradableShares(KlinePointVO bar, int volumeMultiplier) -> long`
  - `PaperTradePricing.maxFillQty(long tradableShares, double participationPct, int requestedQty, String side, boolean cn) -> int`
  - `PaperFeeCalculator.calculate(String side, ResolvedSymbol resolved, BigDecimal notional, boolean etf) -> FeeBreakdown`
  - `FeeBreakdown(commission, stampDuty, transferFee, total)`
- Consumes: P1a 配置属性。

- [ ] **Step 1: 写失败测试**

`PaperTradePricingTest` 断言：买入/卖出滑点价差方向正确；成交价被 high/low 夹取；`amount/close` 优先估算股数；占比 1% 后向下取整；A 股买入不足 100 股返回 0；卖出缩量取上限。  
`PaperFeeCalculatorTest` 断言：A 股卖出含佣金+过户费+印花税；A 股买入无印花税；ETF 无印花税与过户费；美股仅佣金；最低佣金生效。

- [ ] **Step 2: 运行测试确认失败**

运行：`cd my-chat-server && .\mvnw.cmd -q "-Dtest=PaperTradePricingTest,PaperFeeCalculatorTest" test`
预期：编译失败/测试失败（类不存在）。

- [ ] **Step 3: 实现计算器**

使用 4 位小数 `HALF_UP`；`slippageBps + spreadBps/2` 作为单边滑点；ETF 判断复用 `EtfPremiumClient.looksLikeEtf`；美股 `!resolved.cn()`。

- [ ] **Step 4: 运行测试确认通过**

运行：`cd my-chat-server && .\mvnw.cmd -q "-Dtest=PaperTradePricingTest,PaperFeeCalculatorTest" test`
预期：PASS。

- [ ] **Step 5: Commit**

```bash
git add my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/PaperTradePricing.java my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/PaperFeeCalculator.java my-chat-server/src/test/java/com/mychat/apps/papertrade/ledger/PaperTradePricingTest.java my-chat-server/src/test/java/com/mychat/apps/papertrade/ledger/PaperFeeCalculatorTest.java
git commit -m "feat(papertrade): 增加开盘价滑点与费用计算"
```

---

### Task 3: 订单提交改为 PENDING 与取消

**Files:**
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/PaperTradeService.java`
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/entity/dto/PaperOrderRequest.java`
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/entity/vo/PaperOrderVO.java`
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/trader/PaperAiTraderService.java`
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/trader/entity/po/PaperAiDecision.java`
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/trader/entity/vo/PaperAiDecisionVO.java`
- Test: `my-chat-server/src/test/java/com/mychat/apps/papertrade/ledger/PaperTradeServiceTest.java`

**Interfaces:**
- Produces:
  - `PaperTradeService.submitOrder(PaperOrderRequest) -> PaperOrderVO`：写 PENDING，不修改现金/持仓
  - `PaperTradeService.cancelOrder(String orderId) -> PaperOrderVO`：仅 PENDING 可取消
  - `PaperOrderVO.earliestTradeDate/tradeDate/filledQty`
  - `PaperAiDecision.EXEC_ORDERED = "ORDERED"`
  - `PaperTradeService.targetTradeDate(ResolvedSymbol, LocalDateTime shanghaiNow) -> LocalDate`
- Consumes: Task 1 订单字段；现有账户行锁、幂等键、风控参数。

- [ ] **Step 1: 写失败测试**

在 `PaperTradeServiceTest` 增加：
- 开盘前 09:00 下单 → `earliestTradeDate=当天`；09:31 后下单 → 次日（非交易日由结算顺延）；
- 提交后订单 PENDING，账户现金/持仓不变；
- 同一幂等键重复提交返回原 PENDING 订单；
- 取消 PENDING 成功并状态 CANCELLED，取消已成交/已拒绝抛异常；
- AI 决策对应订单 PENDING 时状态为 `ORDERED`。

- [ ] **Step 2: 运行测试确认失败**

运行：`cd my-chat-server && .\mvnw.cmd -q "-Dtest=PaperTradeServiceTest" test`

- [ ] **Step 3: 实现提交/取消**

`placeOrder` 改为 `submitOrder` 的提交语义：去掉 P0 盘后守卫与即时扣款/改仓；校验基础参数后写 PENDING；保留幂等键；`PaperAiTraderService.place` 改为读取返回状态并写 `ORDERED/REJECTED`，不再立即写价值等级；`PaperAiDecisionVO` 暴露订单状态。旧 `placeOrder` 调用点全部迁移。

- [ ] **Step 4: 运行测试**

运行：`cd my-chat-server && .\mvnw.cmd -q "-Dtest=PaperTradeServiceTest" test`
预期：PASS。

- [ ] **Step 5: Commit**

```bash
git add my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger my-chat-server/src/main/java/com/mychat/apps/papertrade/trader my-chat-server/src/test/java/com/mychat/apps/papertrade/ledger/PaperTradeServiceTest.java
git commit -m "feat(papertrade): 订单改为下一交易日开盘挂单"
```

---

### Task 4: 结算引擎与逐笔账本

**Files:**
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/PaperOrderSettlementService.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/entity/vo/SettlementStatsVO.java`
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/PaperTradeService.java`（账本读写/可卖计算/公司行为辅助）
- Test: `my-chat-server/src/test/java/com/mychat/apps/papertrade/ledger/PaperOrderSettlementServiceTest.java`

**Interfaces:**
- Produces:
  - `PaperOrderSettlementService.settleDue() -> SettlementStatsVO`
  - `PaperOrderSettlementService.settleOrder(String orderId) -> PaperOrderVO`
  - `SettlementStatsVO(processed, filled, rejected, pending, eventsApplied)`
  - 每次 FILLED 写 `paper_trade_fill` + `paper_cash_ledger` + 更新 `paper_position` + 订单字段 + AI 决策状态
- Consumes: Task 2 计算器、Task 3 PENDING 订单、`PaperAccountMapper.selectByIdForUpdate`、`PaperPositionMapper.selectByAccountAndSymbolForUpdate`、`MarketQuoteClient.fetchFresh`、`PaperRiskPolicy`。

- [ ] **Step 1: 写失败测试**

`PaperOrderSettlementServiceTest`（Mock 行情/守护/Mapper）覆盖：
- 无目标日 K 保持 PENDING；节假日跳过到下一根 K；停牌 volume=0 拒单 SUSPENDED；
- 开盘前挂单按当天开盘、盘中挂单按次日开盘，成交价含滑点与 high/low 夹取；
- 成交量 1% 上限缩量，买入整手向下，低于一手拒单；卖出按 trade_date 计算 T+1 可卖；
- 现金不足/可卖不足拒单且不写 fill/ledger；AI 价格笼子按实际成交价拒单；
- 成交写 fill（费用拆分）、cash ledger（余额快照）、持仓成本含买入费用、realized_pnl 扣卖出费用；
- 订单/决策状态迁移；重复结算不重复写 fill/cash；
- 同一账户多笔 PENDING FIFO，后单因现金不足拒单。

- [ ] **Step 2: 运行测试确认失败**

运行：`cd my-chat-server && .\mvnw.cmd -q "-Dtest=PaperOrderSettlementServiceTest" test`

- [ ] **Step 3: 实现结算服务**

在账户行锁内按订单 FIFO 处理；先应用到期公司行为（调用 Task 5 接口）；使用 `PENDING` 条件更新防重；写流水时记录 `balance_after`；买入成本含费用，卖出按 trade_date 校验可卖并用政策冷却；成交后更新决策并回写 `applyFillValueTier`。

- [ ] **Step 4: 运行测试**

运行：`cd my-chat-server && .\mvnw.cmd -q "-Dtest=PaperOrderSettlementServiceTest" test`
预期：PASS。

- [ ] **Step 5: Commit**

```bash
git add my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger my-chat-server/src/test/java/com/mychat/apps/papertrade/ledger/PaperOrderSettlementServiceTest.java
git commit -m "feat(papertrade): 实现次日开盘结算与逐笔账本"
```

---

### Task 5: 公司行为事件与应用

**Files:**
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate/PaperCorporateActionService.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate/PaperCorporateActionController.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate/entity/dto/PaperCorporateActionRequest.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate/entity/vo/PaperCorporateActionVO.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate/entity/vo/PaperCorporateActionApplyVO.java`
- Test: `my-chat-server/src/test/java/com/mychat/apps/papertrade/corporate/PaperCorporateActionServiceTest.java`

**Interfaces:**
- Produces:
  - `PaperCorporateActionService.create(request) -> PaperCorporateActionVO`
  - `PaperCorporateActionService.list() -> List<PaperCorporateActionVO>`
  - `PaperCorporateActionService.delete(id)`（已应用事件拒绝删除）
  - `PaperCorporateActionService.applyDue(LocalDate today) -> int`（返回新增应用数）
  - `PaperCorporateActionService.applyToPosition(event, account, position, exDate)`（结算服务在开盘前调用）
- Consumes: V49 事件/应用表、`PaperAccountMapper`/`PaperPositionMapper`/`PaperCashLedgerMapper`。

- [ ] **Step 1: 写失败测试**

覆盖：四种事件按规则改现金/股数/成本；现金分红税后入账并写流水；送转/拆股均价与锁定数量缩放；配股现金足够加仓扣款、不足跳过记录 `INSUFFICIENT_CASH`；除权日未到不应用；除权日后开仓不应用；重复 `applyDue` 不重复应用；未持仓记 `NO_POSITION`。

- [ ] **Step 2: 运行测试确认失败**

运行：`cd my-chat-server && .\mvnw.cmd -q "-Dtest=PaperCorporateActionServiceTest" test`

- [ ] **Step 3: 实现服务与接口**

事件 `ex_date` 当天及以后应用；应用表唯一约束兜底；删除仅允许未应用事件；`details_json` 记录处理结果；在 `PaperOrderSettlementService` 结算前调用 `applyDue`。

- [ ] **Step 4: 运行测试**

运行：`cd my-chat-server && .\mvnw.cmd -q "-Dtest=PaperCorporateActionServiceTest" test`
预期：PASS。

- [ ] **Step 5: Commit**

```bash
git add my-chat-server/src/main/java/com/mychat/apps/papertrade/corporate my-chat-server/src/test/java/com/mychat/apps/papertrade/corporate
git commit -m "feat(papertrade): 支持分红送转拆股配股公司行为"
```

---

### Task 6: 调度、订单/流水/公司行为 API

**Files:**
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/schedule/PaperScheduleManager.java`
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/PaperTradeController.java`
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/PaperTradeService.java`（查询流水）
- Modify: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/entity/vo/PaperOrderVO.java`（成交字段）
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/entity/vo/PaperTradeFillVO.java`
- Create: `my-chat-server/src/main/java/com/mychat/apps/papertrade/ledger/entity/vo/PaperCashLedgerVO.java`
- Test: `my-chat-server/src/test/java/com/mychat/apps/papertrade/PaperTradeControllerP1aTest.java`（如项目已有 controller 测试风格）

**Interfaces:**
- Produces:
  - `PaperScheduleManager` 增加 `settlementFuture`，cron `0 */15 * * * *`，调用 `PaperOrderSettlementService.settleDue()`；无待结算订单时快速返回
  - `POST /ai/apps/paper-trade/orders/{id}/cancel`
  - `POST /ai/apps/paper-trade/orders/settle`
  - `GET /ai/apps/paper-trade/fills?limit=`
  - `GET /ai/apps/paper-trade/cash-ledger?limit=`
  - 既有订单接口返回 PENDING/成交字段

- [ ] **Step 1: 写接口测试**

验证：提交返回 PENDING；取消 PENDING 返回 CANCELLED；查询 fills/cash-ledger 默认 limit 并倒序；settle 手动触发返回统计；非法/不存在订单返回 400/404；公司行为 API 已由 Task 5 覆盖。

- [ ] **Step 2: 运行测试确认失败**

运行：`cd my-chat-server && .\mvnw.cmd -q "-Dtest=PaperTradeControllerP1aTest" test`

- [ ] **Step 3: 实现 API 与调度**

注册调度 future，`@PreDestroy` 取消；控制器保持统一 `Result` 错误码风格；流水查询按账户过滤并限制 1–200 条。

- [ ] **Step 4: 运行测试**

运行：`cd my-chat-server && .\mvnw.cmd -q "-Dtest=PaperTradeControllerP1aTest" test`
预期：PASS。

- [ ] **Step 5: Commit**

```bash
git add my-chat-server/src/main/java/com/mychat/apps/papertrade my-chat-server/src/test/java/com/mychat/apps/papertrade/PaperTradeControllerP1aTest.java
git commit -m "feat(papertrade): 增加结算调度与流水查询接口"
```

---

### Task 7: 前端适配

**Files:**
- Modify: `my-chat-vue3/src/apps/paper-trade/types.ts`
- Modify: `my-chat-vue3/src/apps/paper-trade/api/index.ts`
- Modify: `my-chat-vue3/src/apps/paper-trade/views/PositionsView.vue`
- Modify: `my-chat-vue3/src/apps/paper-trade/views/HistoryView.vue`
- Modify: `my-chat-vue3/src/apps/paper-trade/views/AccountSettingsView.vue`
- Create: `my-chat-vue3/src/apps/paper-trade/components/CorporateActionPanel.vue`
- Test: `npm run build`

**Interfaces:**
- Consumes: Task 6 API 字段与端点。
- Produces: 页面展示 PENDING/ORDERED、取消按钮、成交/资金流水、公司行为管理。

- [ ] **Step 1: 更新类型与 API 客户端**

增加订单 PENDING/成交字段、fills/cashLedger/公司行为类型与 API 方法；决策状态增加 `ORDERED` 文案。

- [ ] **Step 2: 更新持仓页**

提示文案改为“下一交易日开盘按开盘价+滑点成交；盘前/盘中/盘后均可提交”；订单表展示 PENDING/成交数量/成交日，待成交行提供取消按钮；提交后提示待成交。

- [ ] **Step 3: 历史页与设置页**

历史页增加只读“成交流水”“现金流水”表格；账户设置新增公司行为面板（列表、新增、删除未应用事件）。

- [ ] **Step 4: 构建验证**

运行：`cd my-chat-vue3 && npm run build`
预期：退出码 0。

- [ ] **Step 5: Commit**

```bash
git add my-chat-vue3/src/apps/paper-trade
git commit -m "feat(papertrade): 前端适配挂单结算与逐笔流水"
```

---

### Task 8: 文档与最终验收

**Files:**
- Modify: `README.md`
- Modify: `docs/模拟炒股业务流程改进展望.md`

**Interfaces:**
- Consumes: 全部前序任务。

- [ ] **Step 1: 更新 README**

补充 P1a：下一交易日开盘结算、滑点/价差、成交量占比、公司行为、A 股/ETF 完整费用、逐笔流水；Flyway 版本更新到 V49；测试迁移编号同步 +1。

- [ ] **Step 2: 删除展望文档已落地 P1a 条目**

从 `docs/模拟炒股业务流程改进展望.md` 删除“下一交易日成交/公司行为/完整费用/逐笔账本”已实现描述；保留 P1b 指标与回放、P2、P3；同步修正“账本缺口”等过时问题。

- [ ] **Step 3: 全量验证**

运行：`cd my-chat-server && .\mvnw.cmd -q test`，预期退出码 0。  
运行：`cd my-chat-vue3 && npm run build`，预期退出码 0。

- [ ] **Step 4: Commit**

```bash
git add README.md 'docs/模拟炒股业务流程改进展望.md'
git commit -m "docs(papertrade): 同步 P1a 成交与账本文档"
```

---

## Self-Review

- Spec coverage：规格第 3–8 节分别映射到 Task 1（表结构）、Task 2（价格/费用）、Task 3（提交/取消）、Task 4（结算/流水）、Task 5（公司行为）、Task 6（调度/API）、Task 7（前端）、Task 8（文档）；第 9/10 节边界与验收分散到 Task 2–8 的测试与最终验证。
- 类型一致性：统一使用 `PaperOrderSettlementService.settleDue()`、`PaperCorporateActionService.applyDue(LocalDate)`、`PaperFeeCalculator.FeeBreakdown`、`PaperTradePricing.executionPrice(...)`；订单状态常量沿用 P0 扩展。
- 未覆盖检查：Review Focus 五项均有对应测试（Task 4 并发/FIFO/可卖日期，Task 5 公司行为幂等/时间边界，Task 2 费用口径）。
- 比例：计划只规定接口、测试断言与关键规则，不抄写实现体。
