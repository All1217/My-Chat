# 运行中上下文治理（工作记忆）

> 对应方案：`.brainstorm/2026-12-08-run-context-governance/plan-c.md`。默认 `legacy`，不配置即零行为变化。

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
```

| 模式 | 行为 |
| --- | --- |
| `legacy` | 完全走旧 `formatSteps()`；Recorder 仍写记忆账本 |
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
- `StructuredDecisionEngine`：按模式选择 legacy / shadow / working-set；装配失败回落 legacy，并在 MODEL span 写 `memoryMode/plannerChars/plannerLegacyChars/plannerWorkingChars/memoryDegraded`。

## 4. 测量

```powershell
cd my-chat-server
.\mvnw.cmd -Dtest=AgentPromptSizeTest test
Get-Content target\agent-prompt-size\report.md
```

当前夹具（字符口径，构造值）：

| 场景 | legacy | working-set | 降幅 |
| --- | ---: | ---: | ---: |
| PAPER_RESEARCH（3 步、C≈700） | 3,980 | 3,448 | 13.4% |
| MAIN_CHAT（3 步、C≈16k） | 19,076 | 3,238 | 83.0% |
| WORKSPACE_AUDIT（3 步、C≈500） | 3,206 | 2,885 | 10.0% |

结论：收益由 `contextText` 大小决定，不由 600 决定；短上下文场景收益小，不应全局开。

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
- 工作集**没有回读**：Planner 看不到被折成句柄的完整正文；`MAIN_CHAT` 因此只建议 shadow。要真开需要 `context.recall` 动作（下一期）。
- `agent_run_memory` 每步写 1–3 行；默认 legacy 也会记账，若不需要可后续加 `record-in-legacy` 开关。
- 真实流量分布与 chars/token 系数未实测；上面数字是构造夹具，不是线上统计。
