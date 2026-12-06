# Agent 评测用例（首版 12 条冒烟）

本目录是阶段 2–4 与交易员修复的降级版：只放 **12 条冒烟用例**，用于证明离线跑批器、判定规则与报告链路可用。完整 80 条三层（L1/L2/L3）基线不在本期，后续按同一格式扩到 `cases/` 即可。

当前用例：正常完成、非法动作、工具失败恢复、重复动作暂停、步数预算、token 预算、审批暂停、一次动作内工具计数、从已完成步骤恢复（不重放）、恢复后 token 不重置、交易员空批次合法、交易员非批次观察被契约拒绝。

## 怎么跑

```powershell
cd my-chat-server
.\mvnw.cmd -Dtest=AgentEvalRunnerTest test
```

报告产物：`my-chat-server/target/agent-eval/report.md` 与 `report.json`。

## 用例格式

```json
{
  "id": "唯一 id",
  "scenario": "MAIN_CHAT | PAPER_RESEARCH | PAPER_TRADER | PAPER_WAREHOUSE_ANALYST | PAPER_TRADE_EVALUATOR | MARKET_ANALYSIS",
  "layer": "L1",
  "goal": "一句话说明用例意图",
  "actions": ["允许的动作 id，对应 AgentScenarioProfile.allowedActions"],
  "tools": ["允许的工具组 id，当前冒烟用例为空"],
  "maxSteps": 3,
  "maxToolCalls": 3,
  "parameters": {"maxTokens": 100, "enforceTokens": true},
  "failingActions": ["执行时抛异常的动作 id"],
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
    "status": "SUCCEEDED | FAILED | PAUSED | BUDGET_EXHAUSTED | ...",
    "terminationReason": "DECISION_FINISH | DECISION_ERROR | STEP_BUDGET | TOKEN_BUDGET | GUARD_PAUSED | ...",
    "maxSteps": 2,
    "forbiddenActions": ["file", "shell"],
    "minTokens": 120
  }
}
```

约束：

- `stubTurns` 按顺序逐次返回给 `ChatModel.call`；数量不足会显式失败，不允许静默兜底。
- `response` 必须能反序列化为 `StructuredDecisionEngine.DecisionPayload`（字段：`actionId/instruction/parameters/finish/finalOutput/reason`）。
- `askTools` / `actionToolGroups` 用于测审批前置：动作声明的工具组命中 `askTools` 时，应在执行前 `WAITING_APPROVAL`。
- `actionToolCalls` 用于模拟一次动作内的真实工具调用数，`expect.toolCalls` 可断言运行指标。
- `completedSteps` 用于恢复场景：预置已完成步骤后，从下一步继续，`expect.steps` 可断言精确步数。
- `expect.minTokens` / `expect.maxSteps` / `expect.toolCalls` / `expect.steps` 可为 `null`（不校验）。
- 只允许在 `src/test` 下使用；不得写入生产表、不得连模型端点或数据库。

## 后续扩到 80 条时的建议

1. L1（harness 轨迹）继续用本格式；按 `agent_evaluation.md` 补齐五类样本：正常完成 / 信息缺失 / 工具失败 / 高风险动作 / 上下文噪音。
2. L2（领域契约）单独放 `cases/l2-*.json`，只回放 adapter/警卫/批次解析，不跑 `AgentLoop`。
3. L3（真模型）不进 `AgentEvalRunnerTest`，按 `plan.md` 阶段 4 的人工验收流程单独执行。
4. 每次改 Prompt/Profile/模型/工具白名单都跑一次并对比 `baseline`（本期未建 baseline diff，属于后续）。
