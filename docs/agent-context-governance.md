# 运行时上下文治理（生产级 Context Pipeline）

> 状态：2026-12-11 起替代原 Plan C 文档（字符预算 + 头部截断 + recall 翻页）。
> 目标：上下文按 **token** 规划、可压缩、可检索、可观测、可回滚；支撑长任务与多工具链路。
> 关联：`docs/requirements/runtime-context-production/plan.md`、`requirements.html`、`压测场景清单.md`。

## 1. 设计原则

1. **单一预算事实源**：所有上限来自 `TokenBudget`，字符只作为估算兜底；不再在各处写 `MAX_*_CHARS`。
2. **上下文是投影，不是仓库**：完整证据进 `agent_artifact`；进 prompt 的是按预算压缩后的投影，附引用句柄。
3. **确定性优先**：先抽取/去重/首尾保留，再考虑 LLM 摘要；摘要标记 `derived`，可被证据反驳。
4. **类型化**：每条上下文有类型（目标/约束/证据/结论/待办/错误）、来源（step/tool/session）、优先级与 token 估计。
5. **可观测**：每次 MODEL 调用记录预算、占用、截断/压缩、检索命中，可据此定位而不靠调阈值。
6. **可回滚**：`agent.context.mode=legacy` 走旧装配，prompt 逐字一致。

## 2. 结构

```text
Sources                     ContextItem[]                 Pipeline
─────────────────────────────────────────────────────────────────────
Session Memory  ─┐
run working mem ─┼─→ typed items ─→ Allocator(token) ─→ Compressor ─→ Renderer ─→ prompt
uploads / RAG   ─┤                    ↑ 预算/tiers         ↑ 确定性/LLM
artifact store  ─┘                    └─ 保留/压缩/丢弃明细 ─→ MODEL span
```

- `agent/context/ContextItem`：`id/kind/role/source/priority/tokenEstimate/content|ref/trust/step/createdAt`。
- `agent/context/TokenBudget`：`window - outputReserve - safety` → 输入预算；按 tiers（pinned / must / nice）分配。
- `agent/context/ContextAllocator`：按优先级与 token 消耗分配，产出 `retained|compressed|dropped` 三态。
- `agent/context/ContextCompressor`：结构化抽取、去重、tail-aware 截断、必要时 LLM 摘要（token 有上限、失败降级）。
- `service/agent/context/MainChatContextAssembler`：主聊天所有块改走管线；legacy 适配器保留旧 `ContextBlock` 行为。

## 3. 预算模型

```yaml
agent:
  context:
    mode: working-set        # legacy | shadow | working-set
    tokenizer: jtokkit       # 缺省；不可用时退化为 estimator
    output-reserve-tokens: 4096
    safety-margin-tokens: 512
    scenario-budgets:        # 输入预算覆盖（token）
      MAIN_CHAT: 24000
    tiers:
      pinned: 0.15           # 系统/目标/约束，不可压缩
      must: 0.55             # 当前任务直接证据
      nice: 0.30             # 背景、旧证据、长期记忆
```

- 每场景预算由 `llm_model` 窗口与输出预留推导，`scenario-budgets` 可覆盖。
- 分配结果写入 MODEL span：`budgetTokens/usedTokens/pinned|must|nice` 占用、`droppedItems`、`compressedItems`、`compressionRatio`。

## 4. 证据层

- `agent_artifact`：`id/run_id/step_index/kind/content(全文)/tokens/metadata/created_at`；工具输出不再在入口截断 64k，改为全文入库。
- 动作协议：
  - `read_artifact(id, offset, limit)`：按 token 分页，返回头写明 `区间 / 共 N / 是否末段`；
  - `search_evidence(query, k)`：关键词检索（后续可接向量），返回 `id + 摘要 + token 数`；
  - `recall(handle)`：保留一版别名，内部转 `read_artifact`。
- 入上下文的是压缩投影 + 句柄；模型需要细节时按句柄读，不再靠猜字符偏移。

## 5. 记忆统一

- `agent/memory/MemoryFacade`：对上层只暴露三类读取——对话视图、运行记忆、长期记忆。
- 对话层：Session Memory 活动视图 + **一份**摘要（session compaction 或统一 summarizer），删除 `chat_session_summary` 双写。
- 运行层：`agent_run_memory` 继续承载 GOAL/FACT/HYPOTHESIS/DISCARDED/ARTIFACT，但条目改为结构化 `ContextItem`。
- 长期层（新）：`user_profile`（偏好/画像）、`scenario_state`（人设关系、持仓习惯、面试能力）、`performance_history`（历次评分）；按 `scenario + user` 检索，支持编辑与遗忘（删除/过期）。

## 6. 规划与收尾

- 决策提示注入：`剩余步数 / 剩余 token / 可检索证据数 / 当前 tier 占用`。
- 低预算（可用 token < 20%）时提示「收尾优先」；仍不足则触发一次**强制 finish**（只允许输出答复，不再执行动作）。
- 失败码细分：`CONTEXT_BUDGET`（预算不足且无法压缩）、`STEP_BUDGET`、`EVIDENCE_MISSING`；降级答复带已收集证据摘要。

## 7. 监测：复用与新增

现有监测资产直接复用（约 70–80% 骨架）：

| 资产 | 复用方式 |
|---|---|
| `AgentRuntimeMetricsListener` | 直接扩展：沿用 `agent.runtime.*` 命名与 `scenario/status/code` 标签 |
| `AgentTracePublisher` + MODEL span | 沿用 trace 通道；context 明细写 metadata |
| `AgentMonitorService` / 监控页 | 沿用 Run/Step 聚合与趋势，新增 context 卡片 |
| `agent_run_step.metadata`(JSONB) | 存预算/压缩/检索明细，无需新表 |
| 评测 harness（`EvalHarness` + 基线） | 扩 20 条长任务 golden |
| `AgentPromptSizeTest` | 改造为 token 报表 |
| Micrometer + `/actuator/metrics` | 直接暴露新指标 |

新增指标：

```text
agent.context.tokens{scenario,tier,outcome}        # 分配与使用
agent.context.items{scenario,outcome}              # retained/compressed/dropped
agent.context.compression.ratio{scenario,strategy}
agent.context.retrieval{scenario,action,hit}       # read/search 命中
agent.context.artifact.read.duration{action}
agent.context.failures{scenario,code}              # CONTEXT_BUDGET 等
```

## 8. 回滚

- `agent.context.mode=legacy`：走 `ContextAssembler` 旧实现，prompt 逐字一致（特征测试守护）。
- 新表（`agent_artifact`、`user_profile`、`scenario_state`）只增不删；旧表不动。
- 灰度：主聊天先 `shadow` 双跑，再 `working-set`；paper 场景逐个切。

## 9. 已知限制

- tokenizer 与供应商 token 口径可能有 1–3% 偏差，预算留 safety margin。
- LLM 摘要会引入失真，标记 `derived` 且预算受限；关键结论优先保留原文尾部。
- 长期记忆只对新会话生效，历史数据不迁移。
- 强制 finish 只保证「有答复」，不保证质量；质量由最终基准集与压测清单验证。

## 10. 实施状态（2026-12-12，分支 runtime-context-pipeline）

- 已落地：`agent/context/{ContextItem,TokenBudget,TokenEstimator,JtokkitTokenEstimator,ContextAllocator,ContextCompressor,ContextRenderer,LegacyContextAdapter}`、`config/AgentContextProperties`、`agent/artifact/{ArtifactStore,AgentArtifactRecorder}`、`agent/action/{ReadArtifactActionHandler,SearchEvidenceActionHandler}`、`agent/memory/longterm/{LongTermMemoryService,MemoryFacade,DefaultMemoryFacade}`。
- 迁移：V20 `agent_artifact`、V21 `user_profile`/`scenario_state`/`performance_history`（本地 PG 已应用至 v21）。
- 配置：`agent.context.mode=working-set`，仅 `MAIN_CHAT` 开 token 管线（`scenario-budgets.MAIN_CHAT=24000`），`legacy` 可回滚。
- 监测：沿用 `agent.runtime.*`；新增 `agent.context.tokens` / `agent.context.tokens.ratio`，MODEL span 写 `plannerTokens/plannerTokenBudget`。
- 兜底：步预算耗尽时用最实质观察强制收尾（`AgentLoop.bestObservation`）。
- 未完成：长期记忆写回、LLM 摘要、分配器内容去重、20 条离线 golden（当前为 4 条黄金单测 + 压测清单）。
- 补全（同日）：`LongTermMemoryRecorder` 写回 performance/state；`ContextAllocator` 内容去重；`ContextLongTaskTwentyCaseTest` 20 组形状回归（528 测试全绿）。