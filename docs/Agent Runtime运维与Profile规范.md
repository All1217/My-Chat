# Agent Runtime 运维与 Profile 规范

## Profile 配置

所有场景通过 `AgentScenarioProfile` 注册，不在 `AgentRuntime` 中增加场景分支。

- `allowedActions`：允许 Planner 选择的动作。
- `allowedTools`：场景可见工具组；动作只能再取其子集。
- `workflowStrategy`：`orchestrator-workers`、`chain`、`routing` 或 `evaluator-optimizer`。
- `memoryPolicy`：`main-conversation`、`isolated-conversation` 或 `ephemeral`。
- `contextPolicy`：场景上下文装配策略 ID。
- `qualityPolicy`：`none`、`explicit-rubric`、`score-review` 等质量策略。
- `answerPolicy`：最终输出策略 ID。
- `maxSteps` / `maxToolCalls`：硬预算，不能由 Prompt 覆盖。`maxToolCalls` 仍按「动作步数」计数，真实工具调用数写入 `agent_run_step.metadata.toolCalls` 与 Run 指标 `toolCalls`，两者语义不要混用。

当前正式场景：`MAIN_CHAT`、`MARKET_ANALYSIS`、`ROLEPLAY`、`INTERVIEWER`、
`PAPER_RESEARCH`、`PAPER_TRADER`、`PAPER_WAREHOUSE_ANALYST`、`PAPER_TRADE_EVALUATOR`。

## 运行预算与审批配置

`application.yaml` 根级新增 `agent:` 段：

```yaml
agent:
  budget:
    max-duration-ms: 180000
    max-tokens: 16000
    # false = 只记录不熔断；观察真实分布后再打开
    enforce-tokens: false
  approval:
    # 仅面向本机/内网运维：/ai/agent 端点当前无鉴权，请勿暴露公网
    ask-tools: []
    expires-hours: 24
```

- `agent.budget.*` 是 Run 级预算，与 `llm_model.max_tokens`（单次模型输出上限）语义不同。
- `agent.approval.ask-tools` 的值是 `ToolCatalog` 登记的工具组 id（如 `paper-note-batch`）；动作声明的工具组命中即在该动作执行前暂停等待审批。
- 启动期会校验 `ask-tools` 与动作声明的工具组都已在 `ToolCatalog` 登记，写错会直接启动失败。
- 审批过期或明确拒绝后，Run 与对应 step 收口为 `FAILED`，不会再被 `resume` 放行；已批准但超过 `expires-hours` 的审批同样视为未批准。

## Tool 安全等级

- `READ_ONLY`：查询、检索和无副作用计算，可自动执行。
- `REVERSIBLE_WRITE`：工作区文件等可恢复写入；必须有显式根目录和幂等键。
- `HIGH_RISK_WRITE`：交易、外部发送、不可逆发布或敏感数据修改；必须进入 approval。

Profile 白名单与动作工具子集取交集。模拟炒股 Agent 不注册订单、账户写入、任意 SQL、
file 或通用 MCP。订单执行只允许领域 Workflow 在 Java 风控后调用。

当前审批是**动作级**：命中 `ask-tools` 的工具组会让整个动作暂停，不是单次工具调用级；
`ToolCatalog` 中登记的风险等级暂未自动触发审批（默认 `ask-tools: []` 不拦截）。文件、Shell、
下单等动作的副作用等级仍由各自 `AgentAction` 声明，验收时不要误以为 Catalog 等级已自动守门。

## 完成契约与动作输出契约（交易员修复）

- `ScenarioCompletionPolicy`（infra 接口）由业务实现 `PaperTradeCompletionPolicy`：finish 前必须存在成功的 `paper_trade_review`，且该 step 的 `metadata.outputContract=PASSED`。
- `ActionOutputContract`（infra 接口）由业务实现 `PaperTradeDecisionOutputContract`：`paper_trade_review` 的 observation 必须是可解析的 `TradeDecisionBatch`；**`{"decisions":[]}` 合法**，散文/坏 JSON 记 `outputContract=VIOLATED`。
- `AgentLoop` 在动作执行后写入 `outputContract / decisionCount / outputContractReason`；`StructuredDecisionEngine` 只询问完成契约，不再硬编码 papertrade 规则。
- 空候选日/空决策日按成功处理；「有候选但空决策」也不判失败，只在 `paper_ai_run.framework_trace` 中留指标，避免逼模型编造决策。
- `agent_run_step.metadata` 中若出现 `outputContract=VIOLATED`，表示模型输出未过代码级契约，应结合 `outputContractReason` 排查 Prompt/工具。

## 交易员有界重试与 source 列

- `paper_ai_decision.source`（V15）区分 `AI` / `EXIT_SCAN` / `MANUAL` / `LEGACY`；交易员 `recordAiDecisions` 与 Java 兜底写 `AI`，规则出场写 `EXIT_SCAN`。
- 每轮 `callAgent` 前记录 `count(source='AI')` 基线；只有「可重试失败 + 本轮 AI 写入数仍等于基线」才允许重试，默认总尝试 2 次、退避 2s；有 AI 决策行或订单后绝不重试。
- 失败分类写入 `paper_ai_run.error_message` 前缀与 `framework_trace.failureClass`；尝试次数写 `framework_trace.aiAttempts`。
- `app.paper-trade.skip-ai-when-idle=true`（默认）时，空候选且空持仓不调用模型，直接 `paper_ai_run=SUCCEEDED`、`decisions=0`、`orders=0`，不产生 `agent_run`；若要每轮都有 `agent_run`，置 `false`。

## Run / Span 排障

1. 以 `agent_run.id` 定位 Run，检查 `scenario`、`status`、`business_ref` 与错误。
2. 按 `agent_run_step.checkpoint_index` 查看动作、观察摘要、耗时与 checkpoint；`token`/`model` 字段由阶段 1 起真实写入。
3. 从 Trace 区分 MODEL、TOOL、APPROVAL（GUARDRAIL / EVALUATOR 目前只有枚举定义，尚无发布点）。
4. 公开时间线仅显示脱敏摘要；原始 Prompt、模型 reasoning、密钥和完整工具结果不得公开。
5. `business_ref` 用于关联 `paper_research_run`、`paper_ai_run` 或其他领域轮次。

运维/联调入口（**仅本机/内网，无鉴权**）：

- `GET /ai/agent/runs?scenario=&status=&businessRef=&limit=`
- `GET /ai/agent/runs/{runId}`（摘要 + 公开时间线 + 审批）
- `GET /ai/agent/runs/{runId}/approvals`
- `POST /ai/agent/approvals/{approvalId}/decide`（body 必须带 `decidedBy`）
- `POST /ai/agent/runs/{runId}/cancel`
- `POST /ai/agent/runs/{runId}/resume`

## Checkpoint、恢复和审批 Runbook

1. 仅恢复非终态 Run；`SUCCEEDED`、`FAILED`、`CANCELLED`、`BUDGET_EXHAUSTED` 不可恢复。
2. `resume()` 与 `run()` 共用同一条 `WorkflowRunner` 策略路径，并把 checkpoint 已完成步骤传给 `AgentLoop`；从下一步继续，不重放已完成动作。
3. 恢复时以 `agent_run` 已有 token 为基线（`resumePromptTokens/resumeCompletionTokens/resumeModelName`），避免恢复后总账变小；已完成步骤的 token 不再重复相加。
4. `WAITING_APPROVAL` 必须由人工批准对应 `runId + stepIndex + actionId`；恢复时若 Planner 改选动作，会重置同一步骤的审批并要求重新确认，旧动作的批准不会被复用。READ_ONLY 动作命中 `ask-tools` 时会补建占位 step 并写入确定性幂等键。
5. 高风险动作执行前写 approval；拒绝或过期不得自动重放，且会把 Run/step 收口为 `FAILED`；已批准但超过 `expires-hours` 的审批再次决策同样转 `EXPIRED` 并收口。
6. 恢复只从安全边界继续：非 `READ_ONLY` 动作的已完成工具步骤从 journal 回放，不能重复产生副作用；审批暂停后再次进入同一步时，幂等键保证工具只执行一次。`READ_ONLY` 动作不走 journal 幂等键，工具副作用需由工具自身保证。
7. 模拟交易若已有成交，领域轮次不得整体自动重试。

## 指标

Actuator 暴露 `health`、`info`、`metrics`：

- `agent.runtime.runs{scenario,status}`：运行数；可计算成功率。
- `agent.runtime.duration{scenario}`：耗时分布。
- `agent.runtime.tokens{scenario}`：token 用量分布（阶段 1 起为真实值）。
- `agent.runtime.tool.errors{scenario,action}`：Action 步骤失败数（不是工具调用级细分）。
- `agent.runtime.budget.exhausted{scenario}`：预算耗尽数。

Run 结果 `metrics` 还包含：`tokenUsage`、`promptTokens`、`completionTokens`、`modelName`、
`terminationReason`（`DECISION_FINISH / DECISION_ERROR / STEP_BUDGET / TOOL_BUDGET /
TOKEN_BUDGET / DURATION_BUDGET / GUARD_PAUSED / PREPARE_BLOCKED / APPROVAL_WAIT / CANCELLED /
PAUSED_BY_SIGNAL / ACTION_NOT_ALLOWED`）、`toolCalls`（真实工具调用数）、`actionCount`。

排障时同时核对数据库 Run/Step 与应用日志，不以单个公开 NDJSON 事件判断内部状态。

## 评测基线（首版 10 条冒烟）

```powershell
cd my-chat-server
.\mvnw.cmd -Dtest=AgentEvalRunnerTest test
```

- 用例：`src/test/resources/agent-eval/cases/*.json`，格式见 `src/test/resources/agent-eval/README.md`。
- 报告：`target/agent-eval/report.md` 与 `report.json`（status / terminationReason / steps / tokens / elapsedMs）。
- 当前只覆盖 MAIN_CHAT 冒烟：正常完成、非法动作、工具失败恢复、重复动作暂停、步数/token 预算、审批暂停、工具计数、恢复（不重放、token 不重置）。
- 完整 80 条 L1/L2/L3 与 baseline diff 不在本期；扩用例时沿用同一 JSON 格式。

## 类型化输出修复

`StructuredOutputRepairService` 用于 `PAPER_RESEARCH` / `PAPER_TRADER` 等类型化场景：

1. 先按目标 Schema 直接解析。
2. 失败时仅修复结构和字段类型一次，不得新增事实。
3. 领域适配器把修复后的 JSON 回传给业务 Workflow，订单执行仍只允许 Java 风控后调用。

## 模拟炒股桥接

`PaperAgentRuntimeAdapter` 调用 `ScenarioAgentService` 时：

- `businessRef` = `paper_research_run` / `paper_ai_run` 的 ID
- `parameters.asyncJobId` 写入 `agent_run.async_job_id`
- 输出经 `StructuredOutputRepairService` 修复为 `ResearchCardBatch` / `TradeDecisionBatch`
