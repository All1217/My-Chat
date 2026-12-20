# 模拟炒股 P1b-1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (Native) to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 增加每日净值快照、基准对比、TWR/夏普/最大回撤/换手/成本指标与全局样本切线，并接入阶段总结、评估员上下文和业绩分析页。

**Architecture:** V51 新增业绩设置表、净值快照表与阶段总结指标列；纯计算器负责指标公式，`PaperPerformanceService` 负责快照/报告，阶段总结与评估员读取同一套结果，前端新增业绩分析页。

**Tech Stack:** Java 25、Spring Boot 4.2、MyBatis-Plus、PostgreSQL/Flyway、Vue 3/TypeScript、ECharts。

**Spec:** `docs/superpowers/specs/2026-12-20-paper-trade-p1b-design.md`

## Global Constraints

- 在 `test` 分支实现，不合并 main；不升级依赖、不改密钥；UTF-8；中文注释；30 行以上方法分步注释。
- 新迁移从 V51 开始，不修改 V1–V50。
- P1b-2 规则策略历史回放不在本轮。

## Tasks

### Task 1: V51 数据模型、业绩设置服务
- 新建 V51 迁移：`paper_performance_settings`（种子 default）、`paper_equity_snapshot`、`paper_stage_summary` 新指标列。
- 新增实体/Mapper、`PaperPerformanceSettingsRequest/VO`、`PaperPerformanceSettingsService`。
- 测试：默认值、基准校验、无风险利率范围、cutoff 清空。
- 提交：`feat(papertrade): 新增 P1b 业绩数据模型与设置`。

### Task 2: 指标计算器
- 新增 `PaperPerformanceCalculator` 与 `PerformanceMetricsVO`。
- 实现 TWR、基准收益、超额、年化波动/夏普、最大回撤、换手率、成本占比；严格按 spec 口径与 null 边界。
- 测试固定收益序列精确断言；提交：`feat(papertrade): 实现业绩指标计算`。

### Task 3: 净值快照与报告服务
- 新增 `PaperPerformanceService.refreshSnapshot()/report()`、`PaperPerformanceReportVO`、`PaperEquitySnapshotVO`。
- 快照日期取基准最新日 K；校验收盘/阶段开始日/行情完整性；upsert 幂等。
- 报告按阶段隔离，基准取数失败降级，计算整体/样本内/外指标与序列。
- 测试快照守卫、幂等、无快照、基准失败、样本拆分、成交统计；提交：`feat(papertrade): 增加每日净值快照与业绩报告`。

### Task 4: 阶段总结、评估员、wipe 集成
- `PaperStageService.insertSummary` 刷新快照并写入指标；`render` 加指标；`PaperStageSummary` 新字段。
- `PaperTradeEvaluatorService.buildContext` 加 `performance` 摘要与 prompt 提示。
- `PaperTradeAdminService.wipeTraining` 清快照；`PaperTradeAdminWipeTest` 更新；导出白名单加快照表。
- 测试阶段总结指标与 wipe；提交：`feat(papertrade): 阶段总结与评估员接入业绩指标`。

### Task 5: 调度与 API
- `PaperScheduleManager` 增加工作日 15:20 净值快照 future（重挂/取消），快照前先结算。
- 新增 `PaperPerformanceController` 4 个端点。
- 全量后端测试；提交：`feat(papertrade): 增加业绩接口与净值快照调度`。

### Task 6: 前端
- 新增 `PerformanceView.vue` 与路由/菜单“业绩分析”；KPI、ECharts 净值指数曲线、样本内/外卡片、每日快照表、刷新按钮。
- `AccountSettingsView` 增加业绩设置面板；`history/resources.ts` 增加阶段指标列；types/api 补齐。
- `npm run build`；提交：`feat(papertrade): 前端增加业绩分析页`。

### Task 7: 文档清理与最终验收
- 更新 README（P1b、业绩分析页、净值快照任务、V51、测试脚本 V52）。
- 更新 `docs/模拟炒股业务流程改进展望.md`：删除已落地指标条目，保留 P1b-2 历史回放与未解决的回合统计问题。
- 后端全量测试 + 前端构建；独立审查修复后提交：`docs(papertrade): 同步 P1b 业绩评估文档`。

## Review Focus

- 指标公式与样本切线边界（`<= cutoff` / `> cutoff`、样本外起点权益/基准）。
- 快照日期守卫：未收盘日 K 不落快照、周末允许、阶段开始日边界、重复刷新不重复。
- 阶段隔离：手动重置保留旧快照但新阶段报告不混入；wipe 清快照。
- 基准失败降级不影响账户指标；无快照不抛错。
- 阶段总结/评估员/前端与报告口径一致。
