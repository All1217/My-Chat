# 运行时上下文生产级改造 · 验证记录

- **分支**：`runtime-context-pipeline`（从 `9d55807 整理项目内文档` 切出，未合并 main）
- **日期**：2026-12-12
- **范围**：Phase A（token 内核）+ B（证据存储/检索）+ C（长期记忆）+ 集成（工作集/主聊天/监测/收尾）

## 1. 测试结果

```
.\mvnw.cmd -o test
Tests run: 523, Failures: 0, Errors: 0, Skipped: 1
BUILD SUCCESS
```

- 基线：main 上 448 条 → 本分支 523 条（新增 75 条）
- 新增覆盖：token 估算/预算/分配/压缩/渲染（10）、证据存储与 read/search（17）、长期记忆与门面（28）、token 工作集与场景门控（3）、上下文黄金用例（4）、预算兜底（3）、LoopGuard read_artifact 豁免（1）等
- 离线评测 `AgentEvalBaselineTest`（27 条基线）与黄金快照均通过

## 2. 启动与迁移

在本地 PostgreSQL 上启动本分支：

```
Migrating schema "public" to version "20 - agent artifact"
Migrating schema "public" to version "21 - long term memory"
Successfully applied 2 migrations to schema "public", now at version v21
Tomcat started on port 8100
Started Application in 8.919 seconds
/actuator/health -> {"groups":["liveness","readiness"],"status":"UP"}
```

- V20：`agent_artifact`（全文证据 + 索引）
- V21：`user_profile` / `scenario_state` / `performance_history`
- 启动期 `AgentContextProperties.validate()` 通过（mode/scenarios/预算合法）

## 3. 配置

```yaml
agent:
  context:
    mode: working-set
    scenarios: [MAIN_CHAT]      # 只有主聊天走 token 管线，paper 仍走字符预算
    window-tokens: 32000
    output-reserve: 4096
    safety-margin: 512
    scenario-budgets:
      MAIN_CHAT: 24000
    tokenizer: cl100k_base      # jtokkit 1.1.0
```

回滚：`agent.context.mode: legacy`（走原 ContextAssembler，prompt 逐字不变）。

## 4. 监测

- 复用：`agent.runtime.runs/duration/tokens/tool.errors/budget.exhausted/terminations/degraded/guardrail/context.chars/context.saved`
- 新增：`agent.context.tokens{scenario,mode}`、`agent.context.tokens.ratio{scenario}`
- MODEL span 新增：`plannerTokens`、`plannerTokenBudget`（工作集 token 模式下）
- 监控页/`failureStats` 沿用 `AgentMonitorService`，无需改动

## 5. 已实现 / 未实现（对照 plan.md）

| 计划项 | 状态 | 说明 |
|---|---|---|
| token 预算内核（ContextItem/Budget/Allocator/Compressor/Renderer） | ✅ | `agent/context/*`，legacy 适配保留 |
| `agent_artifact` + `read_artifact` / `search_evidence` | ✅ | 全文入库，分页带区间头；`recall` 保留别名 |
| 工作集 token 化（按场景 MAIN_CHAT） | ✅ | `WorkingMemoryAssembler` token 路径，场景白名单 |
| 主聊天装配 token 化 | ✅ | `MainChatContextAssembler` token 路径 |
| 长期记忆 + `MemoryFacade` | ✅ 读写 | 主聊天注入 `memory.longterm` 块；`LongTermMemoryRecorder` 在 Run 结束写 performance/state |
| 预算提示 | ✅ | 剩余步数提示 + 低预算收尾指引（token 剩余待接） |
| 强制收尾 | ✅ 部分 | 步预算耗尽用最实质观察兜底；工具预算路径未加 |
| 20 条长任务 golden | ✅ 上下文层 | 20 组「证据长度 × token 预算」形状回归 + `压测场景清单.md`（70+ 条人工压测）；未扩到端到端 20 条离线评测 |
| LLM 摘要压缩 | ❌ | 本期只做确定性「保尾部」压缩；摘要留接口未接模型 |
| 去重 | ✅ | 分配器内容级去重（同文只保留高优先级一份）+ Governor 观察去重 |
| 监测扩展 | ✅ 部分 | token 使用量/占比；截断/压缩/检索明细尚未单独打点 |

## 6. 未验证项

- **真实模型回归**：本机无可用 `OPENAI_API_KEY`，未跑真实长材料任务；token 收益与答案质量需在作者 IDEA 环境按压测清单验证。
- **长期记忆写入链路**：表与读路径已就绪，尚未在 run 完成后写 `performance_history` / `scenario_state`。
- **paper 场景 token 化**：按计划只开 MAIN_CHAT，paper 仍字符预算，未迁移。

## 7. 建议下一步

1. 用 `压测场景清单.md` 的 A/B/C/E 四组先跑真实模型，重点看 `plannerTokens` 与答案是否不再出现「证据够却未完成」。
2. 把 20 组形状回归扩成端到端离线评测，接入 CI 门槛（0 截断失败、token ≤120%）。

## 8. 补全记录（2026-12-12 晚）

- **长期记忆写回**：新增 `agent/memory/longterm/LongTermMemoryRecorder`（`AgentRunListener`，`@Order(120)`），Run 结束写 `performance_history`（成功 1 分/失败 0 分 + status/token/steps）与 `scenario_state`（lastRun/lastStatus/token），异常 fail-open；单测 3 条。
- **分配器内容去重**：`ContextAllocator` 用 `ContextCompressor.dedupeKey` 去重，同文只保留优先级最高一份并计入 dropped；单测覆盖。
- **20 组长任务回归**：`ContextLongTaskTwentyCaseTest` 覆盖 500–100000 字证据 × 200–5000 token 预算，断言「不超预算 / 保留则保尾部 / 丢弃有计数」；另含去重用例。
- 测试从 523 → **528** 全绿。
## 9. 自动化测试后的修复（2026-12-11 晚）

- **D1**：`LoopGuard` 对 `recall` / `read_artifact` 的「同动作+同指令」不再判死；`RecallActionHandler` 空句柄改为「不要重复 recall」的可执行提示；`StructuredDecisionEngine` 证据回读提示补「没有句柄不要回读」。
- **D2**：所有 MODEL span 写 `scenario`；主聊天首步的 token 估算/预算经 `Assembly → ChatTurnContext → request.parameters` 写入 `plannerTokens/plannerTokenBudget`。
- 测试：529 通过 / 0 失败 / 1 跳过。已于 2026-12-11 22:49 重启 8100 后 live 复测：TC-07 通过（run main-b6e18bd2），指标 scenario=MAIN_CHAT，首步 span 含 plannerTokens。