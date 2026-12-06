# SDD ledger — plan: temp/plan.md（Stage 1）

Pre-flight: S1 无跨阶段共享接口冲突；本阶段新增 AgentUsageSink / WorkerReply / AgentBudgetProperties 均在本阶段内消费。

Task 1（阶段 1：真实计量与预算/终止）: complete
- tests: `\.\mvnw.cmd test` → 220 tests, 0 failures, 0 errors, 1 skipped（BUILD SUCCESS，EXIT=0）
- S1 专项: AgentLoopTokenAccountingTest 3 + StructuredDecisionEngineUsageTest 2 + AgentRunRepositoryTokenPersistTest 2 + AgentBudgetPropertiesTest 2 = 9/9 通过
- 迁移/依赖/前端: 零变更（`git status` 核对）
Ruling: 未执行 executing-plans 的 commit 步骤 —— temp/plan.md 全局规则明确「不自动 git commit」，以工作区 diff 作为交付；cost if wrong: 用户需自行提交，无代码影响。
Ruling: 未新增「结构化解析失败」用例 —— `responseEntity` 依赖真实 ChatClient 语义，mock 只能测调度；风险已在 plan 3.5 标注并用现有 220 测试兜底；cost if wrong: 真实端点解析异常语义若有差异，需后续联调发现。

Final review: 子智能体 fresh review（未改文件）— 0 Critical / 4 Important / 8 Minor。
Final: Ruling: Worker usage 只计 ToolCallingAdvisor 最后一轮（`ProfileToolCapability.java:54`）— per-call `chatResponse()` 是 plan-a 既定实现；修法需引入 CallAdvisor（plan-b 路线）并改变记账接缝，超出 S1 计划范围 — 留到 S3 工具/审批平面同批引入；cost if wrong: paper 多工具轮 token 系统性偏低。
Final: Ruling: general / retrieve_kb / interviewer / roleplay / rubric 评测仍不计量（`GeneralActionHandler` 等）— plan S1 变更清单明确只覆盖 7 个 ProfileToolCapability handler，扩到直接 ChatClient 调用属于范围扩张 — 列为 S2/S3 前补项；cost if wrong: 主聊天无工具/知识库路径 token 仍为 0。
Final: Ruling: 结构化解析失败那一次调用的 usage 漏计（`StructuredDecisionEngine.java:90-100`）— 与上一 ruling 同源，需 Advisor 或自定义 converter 包装，S1 不引入；cost if wrong: 决策失败重试路径 token 偏低。
Final: Ruling: 暂停/恢复时 run 级 token 可能被覆盖（`AgentRunRepository.completeRun`）— S1 无可达的「带 usage 且非终态暂停」调用方（PAUSED 暂无 resume 入口，S4 才接）；已在 S4 验收项「恢复后 token 累计不重置」中覆盖 — cost if wrong: S3 开启审批后需在 S4 一并修正。
Final: minor (deferred): replay 分支未合并本轮 Planner usage（`AgentLoop.java:114-120`）。
Final: minor (deferred): `UsageTotals.addStep` 未像 `addSteps` 那样对仅 `tokenUsage` 的旧步骤补差额（`AgentLoop.java:312-316`）。
Final: minor (deferred): PaperTrader 收批异常路径 usage 记 0（`PaperTraderActionHandler.java:128-131`）。
Final: minor (deferred): `WorkerReply.metadata` 的 `Map.of` 对 null toolName 不安全（`ProfileToolCapability.java:90-100`）。
Final: minor (deferred): 测试可补强（enforce=false+finish 断言、真实 ChatClient+stub ChatModel、预算参数透传断言）。
Final: minor (deferred): `completeRun` 在 model 缺失时写入空串（`AgentRunRepository.java:163`）。
Final: minor (deferred): 六个 handler 残留 `java.util.Map` import；`ScenarioAgentServiceTest` 用全限定类名。
