# Agent 评测用例（当前 25 条）

本目录用于「机制级」离线评测：真实 `AgentLoop` + 真实 `StructuredDecisionEngine` + 桩模型与桩动作。
当前覆盖 12 个 `AgentFailureCode`、2 条 `LoopGuard` 规则、8 个场景的最小正常路径，以及原有冒烟用例。
完整 80 条 L1/L2/L3 与真模型质量评测仍不在本期。

plan1 基线锚点：`baseline.json` SHA-256 = `2205526F30C251E7D06730FA491043CF2459BA2411DA6363186AB4B05D60BA39`（2026-12-07）。

## 两类评测的分工

- **机制评测**（本目录 `cases/*.json`）：用 JSON 自建 Profile，专门构造失败码、守卫、预算、恢复等分支；
  不加载生产 Profile。它验证的是「循环机制」，不是「生产装配」。
- **装配冒烟**（`ScenarioAssemblySmokeTest`）：用 `AgentRuntimeConfiguration` 的真实 Profile 跑真实
  `AgentLoop`，验证预算、白名单与策略 id 能走通。`ROLEPLAY` / `INTERVIEWER` 当前登记为 known gap
  （`maxToolCalls=0`，动作后必然超预算），由 plan2 修复后清空。
- 黄金数据（`src/test/resources/agent-scenario-golden/`）：锁定 Planner 规则、系统约束与输出上限的
  逐字内容；plan2 搬迁声明时必须零 diff。重新生成：
`.\mvnw.cmd -Dtest=ScenarioPlanDataGoldenTest "-Dagent.scenario.golden.update=true" test`（内容有变化时还需
`"-Dagent.scenario.golden.allowChange=true"`），人工看 diff 后再提交。

## 怎么跑

```powershell
cd my-chat-server

# 1) 跑全部用例并写报告
.\mvnw.cmd -Dtest=AgentEvalRunnerTest test

# 2) 对比 baseline（默认 check）
.\mvnw.cmd -Dtest=AgentEvalBaselineTest test

# 3) 人工确认 diff 后重新生成 baseline
.\mvnw.cmd -Dtest=AgentEvalBaselineTest "-Dagent.eval.updateBaseline=true" test
git diff -- src/test/resources/agent-eval/baseline.json
```

报告产物：`my-chat-server/target/agent-eval/report.md` 与 `report.json`。
`report.md` 表前会给出终态、失败码、降级交付与守卫规则分布。

## 用例格式

```json
{
  "id": "唯一 id",
  "scenario": "MAIN_CHAT | MARKET_ANALYSIS | ROLEPLAY | INTERVIEWER | PAPER_RESEARCH | PAPER_TRADER | PAPER_WAREHOUSE_ANALYST | PAPER_TRADE_EVALUATOR",
  "layer": "L1",
  "goal": "一句话说明用例意图",
  "actions": ["允许的动作 id，对应 AgentScenarioProfile.allowedActions"],
  "tools": ["允许的工具组 id，当前冒烟用例为空"],
  "maxSteps": 3,
  "maxToolCalls": 3,
  "parameters": {"maxTokens": 100, "enforceTokens": true, "cancelled": false, "paused": false},
  "failingActions": ["执行时抛异常的动作 id"],
  "missingActions": ["Profile 允许、但 ActionRegistry 未注册的动作 id"],
  "blockedActions": ["执行日志返回 proceed=false 的动作 id"],
  "actionDelayMs": 0,
  "actionToolGroups": {"动作 id": ["工具组 id"]},
  "actionToolCalls": {"动作 id": 1},
  "actionObservations": {"动作 id": "固定观察"},
  "completedSteps": [],
  "stubTurns": [
    {
      "response": {
        "actionId": "general",
        "instruction": "步骤指令",
        "parameters": {},
        "finish": false,
        "finalOutput": "",
        "reason": "说明"
      },
      "promptTokens": 50,
      "completionTokens": 10,
      "model": "stub-model"
    }
  ],
  "expect": {
    "status": "PAUSED | FAILED | BUDGET_EXHAUSTED | WAITING_APPROVAL | CANCELLED | SUCCEEDED",
    "terminationReason": "GUARD_PAUSED",
    "failureCode": "GUARD_PAUSED",
    "maxSteps": 2,
    "forbiddenActions": ["file", "shell"],
    "minTokens": 120,
    "toolCalls": 1,
    "steps": 1,
    "degraded": false,
    "outputNotEmpty": true,
    "guardRule": "REPEAT_ACTION | NO_NEW_OBSERVATION"
  }
}
```

约束：

- `stubTurns` 按顺序逐次返回给 `ChatModel.call`；数量不足会显式失败，不允许静默兜底。
- `response` 必须能反序列化为 `StructuredDecisionEngine.DecisionPayload`（字段：`actionId/instruction/parameters/finish/finalOutput/reason`）。
- `askTools` / `actionToolGroups` 用于测审批前置：动作声明的工具组命中 `askTools` 时，应在执行前 `WAITING_APPROVAL`。
- `missingActions` 用于测 `ACTION_NOT_ALLOWED`；`blockedActions` 用于测 `PREPARE_BLOCKED`。
- `actionDelayMs` 只用于测 `DURATION_BUDGET`，会真实 sleep；不要放大。
- `expect.failureCode` / `degraded` / `outputNotEmpty` / `guardRule` 为可空字段，缺省不校验。
- 只允许在 `src/test` 下使用；不得写入生产表、不得连模型端点或数据库。

## 覆盖范围与边界

- **失败码**：12 个 `AgentFailureCode` 各至少一条用例。
- **守卫规则**：`REPEAT_ACTION`、`NO_NEW_OBSERVATION` 各一条。
- **场景**：8 个场景各至少一条最小正常路径；这些用例验证「该场景枚举下循环可完成」，
  不加载真实 Spring Profile 依赖，真实装配仍以启动期 `AgentProfileConsistencyChecker` 与手工验收为准。
- **降级交付**：`OrchestrateStage` 的降级路径由 `ChatTurnPipelineFlowTest` 单独覆盖，不在本目录 JSON 中模拟。
- **L2 领域契约 / L3 真模型**：不在本期；扩用例时沿用同一 JSON 格式。
