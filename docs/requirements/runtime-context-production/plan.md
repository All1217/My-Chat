# 运行时上下文升级到生产级（加速版）

- **类别**：业务调整
- **分类判据**：Gate 1 无「已商定的预期行为」被违背；Gate 2 要的是系统行为（上下文管线换代 + 记忆统一）；Gate 3 属「改进已有」，非从零新建。
- **状态**：可执行（范围 / 结构 / 验收已确认；**按用户要求取消中间验收，连续开发到最终验收**）
- **关联需求文档**：`requirements.html`
- **关联设计文档**：`docs/agent-context-governance.md`（已按本方案覆盖重写）
- **关联清单**：`压测场景清单.md`（长期逐条打勾）
- **基准日期**：2026-12-11

## 1. 问题陈述

运行时上下文是「字符预算 + 头部截断 + 手工 recall 翻页」：预算硬编码 6 处、只做 `substring(0,keep)`、证据按字符 offset 翻页、三层记忆各自截断、只有字符指标。实测 4101 字证据包撞 4000 字预算 → 连续 recall 5 次 → 6 步预算耗尽，答案丢失。调上限只是把阈值挪到下一个任务难度之下。

**最终成功判据**：

1. 20 条长任务 golden **0 上下文截断失败**；成功率不低于现状，token ≤120%，P95 延迟 ≤+20%；
2. 6 万字证据 ≤2 次 `read/search` 拿到所需片段，offset 越界为 0；
3. MODEL span 可读 token 预算/占用/压缩/检索明细；
4. 现有 448 单测、27 评测、16 快照不回归；
5. `agent.context.mode=legacy` 一键回滚且 prompt 逐字一致。

## 2. 范围

**覆盖**：`agent/context/*`（ContextItem/TokenBudget/Allocator/Compressor/legacy 适配）、`agent/memory/*`（结构化条目、MemoryFacade、长期记忆）、`agent/action/*`（read_artifact/search_evidence）、`StructuredDecisionEngine`（预算头与强制收尾）、`MainChatContextAssembler`、`OrchestrateDialogueContextService`、`AgentMemoryProperties`、Flyway V20+（artifact / 长期记忆 / 指标字段）、评测与文档。

**不做**：通用 Agent 框架 / 图编辑器 / 多租户 / 插件市场；不升级模型、不换向量库、不引消息队列；不改前端交互（最多只读指标页签）；不迁移历史 `spring_ai_chat_memory`；本期不做 Evaluation Engine / ScenarioPackage。

## 3. 开发路线（无中间验收，连续开发）

> 按用户要求不设阶段验收；每步只要求 `mvnw compile` 与相关单测通过即可继续，最终一次性验收。

**Phase A｜预算内核与监测（约 2 天）**

- 引入 `jtokkit`；`TokenBudget`（窗口 − 输出预留 − 安全余量）+ tiers 分配；`ContextItem` + `ContextAllocator` + legacy 适配。
- `ContextBudgetPolicy` 字符槽位退居兜底；统一配置入口 `agent.context.*`。
- 扩展 `AgentRuntimeMetricsListener`：`agent.context.tokens/items/compression.ratio`；MODEL span 写预算与三态明细。

**Phase B｜证据层与压缩（约 1.5 天）**

- V20 `agent_artifact` 全文存储；`read_artifact(id, offset, limit)`、`search_evidence(query, k)`；`recall` 转别名。
- 压缩器：结构化抽取、去重、tail-aware 截断、LLM 摘要（derived，限 token，失败降级）。
- 工具入口取消 64k 硬截断，改为全文入库 + 入上下文按预算压缩。

**Phase C｜记忆统一与预算规划（约 1.5 天）**

- `MemoryFacade`：对话视图 / 运行记忆 / 长期记忆三类读取；对话层只保留一份摘要。
- 长期记忆：`user_profile`、`scenario_state`、`performance_history`；按场景+用户检索，支持编辑与遗忘。
- 决策提示注入剩余步数 / 剩余 token / 可检索证据数；低预算强制 finish；失败码细分 `CONTEXT_BUDGET / STEP_BUDGET / EVIDENCE_MISSING`。

**Phase D｜基线、灰度与交付（约 1 天）**

- 20 条长任务 golden（长材料 ×5、超预算证据 ×5、多工具链路 ×5、历史失败复现 ×5）。
- 主聊天 `shadow` 双跑 → `working-set`；paper 场景逐个切换，`legacy` 保回滚。
- 产出 `verification.md`、`压测场景清单.md`，更新 `docs/agent-context-governance.md` 与问题日志。

## 4. 最终验收（一次性，不设中间门槛）

| # | 验收标准 | 判定方式 |
|---|---|---|
| 1 | 20 条 golden 因上下文截断失败 = 0 | 评测脚本 |
| 2 | 成功率 ≥ 现状；token ≤120%；P95 延迟 ≤+20% | 对比报告 |
| 3 | 6 万字证据 ≤2 次 read/search，无 offset 越界 | golden 断言 |
| 4 | MODEL span 含 token 预算/占用/压缩/检索明细 | trace 抽查 |
| 5 | 同一会话同一事实只出现一次 | fingerprint 单测 |
| 6 | 删除用户后长期记忆检索为空 | 单测/手工 |
| 7 | 低预算场景必有强制收尾，答复非空 | golden |
| 8 | legacy prompt 与旧版逐字一致 | 特征测试 |
| 9 | 448 单测 / 27 评测 / 16 快照全绿 | `mvnw test` |

## 5. 监测复用

约 **70–80%** 骨架直接复用：`AgentRuntimeMetricsListener`（`agent.runtime.*` 命名与标签体系）、`AgentTracePublisher` + MODEL span、`AgentMonitorService` 与监控页、`agent_run_step.metadata`(JSONB)、评测 harness、`AgentPromptSizeTest`（改 token 报表）、Micrometer `/actuator/metrics`。仅新增 token/截断/压缩/检索指标，详见 `docs/agent-context-governance.md` §7。

## 6. 风险与依赖

| 项 | 说明 | 应对 |
|---|---|---|
| tokenizer 口径差 | 供应商 token 计数与 jtokkit 有 1–3% 偏差 | safety margin + span 标注 |
| Prompt 漂移 | 结构化上下文改变模型行为 | shadow 双跑 + 27 评测 + 逐场景灰度 |
| 成本上升 | 上下文更完整推高 token | 硬门槛 ≤120%，确定性压缩优先 |
| 迁移风险 | 摘要双写、长期记忆新表 | 新会话生效、旧数据只读、V20 可回滚 |
| 时间 | 加速版约 6 天 | 无中间验收；每日只做编译与单测 |

**依赖**：模型窗口参数（供应商 + `llm_model` 表）、PostgreSQL、现有 Session Memory 与工作记忆。

## 7. 交付物

- [x] `ContextItem` / `TokenBudget` / `ContextAllocator` / `ContextCompressor` + legacy 适配
- [x] `agent_artifact` + `read_artifact` / `search_evidence`（`recall` 保留别名）
- [x] `MemoryFacade` + 长期记忆三表 + `LongTermMemoryRecorder` 写回
- [x] 预算感知提示与强制收尾（步预算路径）
- [x] 20 组长任务形状 golden（`ContextLongTaskTwentyCaseTest`）+ 压测清单（端到端 20 条离线评测待扩）
- [x] `verification.md`
- [x] `压测场景清单.md`（长期打勾）
- [x] `docs/agent-context-governance.md` 已重写并补实施状态
- [x] `requirements.html` 同步
