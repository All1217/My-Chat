# 运行中上下文治理（工作记忆）

> 对应方案：`.brainstorm/2026-12-08-run-context-governance/plan-c.md`。默认 `legacy` 且 legacy 不记账，prompt 层零行为变化；本文档同时覆盖 Plan C 的进阶项（recall / Worker brief / 6 场景 / 预算派生 / 指标）。

## 1. 解决什么

单个 Run 里 Planner 每步都重发同一段 `contextText`，并把步骤观察按 600 字符头部截断后全量拼接。带附件的主聊天里，`contextText` 占整 Run 输入成本九成以上；长任务里，历史步骤又把真正的结论挤出窗口。

本实现给 Run 建一份**运行工作记忆**（GOAL / FACT / HYPOTHESIS / DISCARDED / ARTIFACT），在观察写入时做确定性治理，在 Planner 装配时按预算生成工作集；默认关闭，按场景灰度。

## 2. 三种模式

```yaml
agent:
  memory:
    mode: legacy              # legacy | shadow | working-set
    scenarios: []             # working-set 白名单（枚举名）
    shadow-scenarios: []      # 只记账、仍发 legacy 的场景
    max-total-chars: 4000
    tail-steps: 2
    first-step-full: true
    record-in-legacy: false   # legacy 默认不记账，避免默认配置新增 DB 写放大
    scenario-budgets: {}      # 每场景覆盖；留空用影子账本 p50×0.6
```
当前灰度（`application.yaml`）：

```yaml
scenarios:
  - PAPER_RESEARCH
  - PAPER_WAREHOUSE_ANALYST
  - PAPER_TRADER
  - PAPER_TRADE_EVALUATOR
  - MARKET_ANALYSIS
  - WORKSPACE_AUDIT
  - MAIN_CHAT
shadow-scenarios: []
```

`MAIN_CHAT` 已随 recall 动作切到 working-set：第 1 步保真，后续步骤用工作集；Planner 需要完整正文时调用 `recall`。如果 recall 命中率或最终答复质量不达标，把 `MAIN_CHAT` 从 `scenarios` 挪回 `shadow-scenarios` 即可。

| 模式 | 行为 |
| --- | --- |
| `legacy` | 完全走旧 `formatSteps()`；默认不写记忆账本（`record-in-legacy=true` 才写） |
| `shadow` | 仍发 legacy，但同时装配工作集并把长度写进 MODEL span metadata（`memoryMode=shadow`） |
| `working-set` | 白名单场景从第 2 步起发工作集；第 1 步按 `first-step-full` 决定是否仍发全量 |

Plan C 的灰度建议：

```yaml
agent:
  memory:
    mode: working-set
    scenarios: [PAPER_RESEARCH]
    shadow-scenarios: [MAIN_CHAT]
```

## 3. 结构

- `agent/memory/ObservationGovernor`：确定性治理，不调模型。有 `outputContract` 写契约结论；有 `citations` 写命中数；其余写首 300 字 + 产物句柄；重复观察折叠；失败只留原因。
- `agent/memory/RunWorkingMemory`：分区条目 + 最近步骤窗口 + 去重键。
- `agent/memory/WorkingMemoryAssembler`：复用 `ContextAssembler` 的预算/报告/fingerprint；目标 pinned，事实/产物优先，旧步按 priority 自然让位。
- `agent/memory/WorkingMemoryRecorder`：`AgentRunListener` 写时钩子，`@Order(100)` 晚于持久化监听器；异常全部 fail-open。
- `agent/memory/PersistentWorkingMemoryStore`：进程内缓存 + `agent_run_memory`（V18）幂等 upsert；DB 异常只告警。
- `StructuredDecisionEngine`：按模式选择 legacy / shadow / working-set；装配失败回落 legacy，并在 MODEL span 写 `memoryMode/plannerChars/plannerLegacyChars/plannerWorkingChars/memoryFingerprint/memoryOriginalChars/memoryRetainedChars/memoryTruncatedSlots`；空记忆写 `memoryEmpty=true`，真降级写 `memoryDegraded=true`。
- `agent/action/RecallActionHandler`：新增只读 `recall` 动作。Planner 用 `art:s3#batch` 句柄回读该 ACTION 步骤的完整 `output_summary`（上限 2000 字符），命中失败返回可见失败观察而不是抛错。
- `ActionPromptSupport`：工作集模式下 `AgentDecision.parameters.workerBrief` 携带工作集摘要，Worker 侧不再重复吃完整 `contextText`；legacy 无 brief 时行为不变。
- `agent/memory/MemoryBudgetDeriver`：启动后及每日 04:00 从 MODEL span 的 shadow/working-set 账本算每场景 `plannerLegacyChars` 的 p50×0.6，夹在 1200–8000，写进程内派生预算；显式 `scenario-budgets` 优先。
- `AgentRuntimeMetricsListener`：新增 `agent.runtime.context.chars{scenario,mode}` DistributionSummary 与 `agent.runtime.context.saved` Counter。
- `WorkingMemoryAssembler` 增加 `run.progress` 块：连续同动作 ≥2 次时提示“若终态已满足请 finish”，抑制工作集下重复空转。

### 稳定键与 SUPERSEDE

paper 动作已内置稳定键：`paper_research`→`paper-research`、`paper_warehouse_analyze`→`paper-warehouse`、
`paper_trade_evaluate`→`paper-evaluate`、`paper_trade_review`→`paper-trader`。同动作跨步写入时，旧条目标成
`SUPERSEDED` 并存档为 `<key>@superseded`，新条目继续使用稳定键；不同动作之间不会互相覆盖。

自定义动作也可以在自己的 `AgentStepResult.metadata` 里放 `memoryKey` 来加入同一机制。没有 `memoryKey` 时按步号生成键，只保证"同一步重放幂等"。

## 4. 测量

```powershell
cd my-chat-server
.\mvnw.cmd -Dtest=AgentPromptSizeTest test
Get-Content target\agent-prompt-size\report.md
```

当前夹具（字符口径，构造值）：

| 场景 | legacy | working-set | 降幅 |
| --- | ---: | ---: | ---: |
| PAPER_RESEARCH（3 步、C≈700） | 3,988 | 3,409 | 14.5% |
| MAIN_CHAT（3 步、C≈16k） | 19,084 | 3,157 | 83.5% |
| WORKSPACE_AUDIT（3 步、C≈500） | 3,214 | 2,804 | 12.8% |

结论：收益由 `contextText` 大小决定，不由 600 决定；短上下文场景收益小，不应全局开。以上是构造夹具，不是线上统计；token/char 系数未实测。

影子账本 SQL：

```sql
SELECT run_id, checkpoint_index,
       metadata->>'memoryMode'          AS mode,
       (metadata->>'plannerChars')::int AS sent,
       (metadata->>'plannerLegacyChars')::int AS legacy,
       (metadata->>'plannerWorkingChars')::int AS working
FROM agent_run_step
WHERE step_type = 'MODEL' AND metadata ? 'memoryMode'
ORDER BY sequence_no DESC LIMIT 40;
```

## 5. 不回归与回滚

- 默认 `legacy`，旧 `formatSteps` 由 `LegacyStepFormatter` 逐字保留（`LegacyStepFormatterTest` 特征测试）。
- 10 场景装配冒烟、27 条评测基线、16 份黄金快照均不变。
- 回滚：`agent.memory.mode=legacy`；或删 `V18` 前的代码提交。表与历史行可保留，不影响旧路径。

## 6. 已知限制

- `ContextBlock` 只支持保头裁剪，最近步骤块内顺序由 Governor 约定，不是类型保证。
- `recall` 只能回读 `agent_run_step.output_summary`（本身上限 4096）且要求 `art:sN` 形式的句柄；不重建完整无损正文，也不支持跨 Run 回读。
- `PAPER_RESEARCH` 已注册 `PaperResearchOutputContract`：observation 必须含可解析的 `ResearchCardBatch`，story ≤80 字、`risks/signalTags/evidenceRefs` 必须是字符串数组；契约结论与卡片数会进入事实区。真实模型若只调用工具、不写批次 JSON，会得到 `outputContract=VIOLATED`（不阻断动作，只影响记忆事实与看板）。
- 恢复/驱逐后 `recent` 为空时，引擎会用 `completedSteps` 重建最近 `tail-steps` 窗口；更早的窗口不重建。
- `agent_run_memory` 没有 retention/清理策略；默认 legacy 不记账，只有 shadow/working-set 才写。
- V18 / mapper 的 `ON CONFLICT`、JSONB 与 FK 已在本地真实 PostgreSQL 验证；仓库内仍没有自动化 Testcontainers 集成测试。
- 治理器异常只 WARN，Planner 看到的是"事实为空"而不是显式降级行；排障看 MODEL span 的 `memoryEmpty` / `memoryDegraded`。
- 连续同动作有 `run.progress` 提示 + `LoopGuard` 三次硬暂停（`REPEAT_ACTION`），不再滑到 `STEP_BUDGET`；暂停仍是异常终态，需要看 trace 决定是否调 prompt/策略。
- `MAIN_CHAT` 已切 working-set 并具备 recall；但仍需观察 finalOutput 质量，异常时回退 shadow。
- legacy 模式下 prompt 不变，但 MODEL span metadata 会新增 `memoryMode/plannerChars/...` 字段；如果有外部按 metadata 全量对比，需要知悉。
