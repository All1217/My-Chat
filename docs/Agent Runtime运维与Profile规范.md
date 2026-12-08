# Agent Runtime 运维与 Profile 规范

## Profile 配置

所有场景通过 `agent/scenario/*` 的声明类注册：一个场景 = 枚举 + 声明 + smoke。不在 `AgentRuntime`、决策器或上下文工厂中增加场景分支。

- `allowedActions`：允许 Planner 选择的动作。
- `allowedTools`：场景可见工具组；动作只能再取其子集。
- `workflowStrategy`：`orchestrator-workers`、`chain`、`routing` 或 `evaluator-optimizer`。
- `memoryPolicy`：`main-conversation`、`isolated-conversation` 或 `ephemeral`。
- `contextPolicy`：场景上下文装配策略 ID。
- `qualityPolicy`：`none`、`explicit-rubric`、`score-review` 等质量策略。
- `answerPolicy`：最终输出策略 ID。
- `maxSteps` / `maxToolCalls`：硬预算，不能由 Prompt 覆盖。`maxToolCalls` 仍按「动作步数」计数，真实工具调用数写入 `agent_run_step.metadata.toolCalls` 与 Run 指标 `toolCalls`，两者语义不要混用。
- `systemConstraint`：场景系统约束；空串回落通用默认句。
- `plannerGuidance`：Planner 强制规则；空串表示无额外规则。
- `finalOutputLimit`：finish 时 finalOutput 最大字数；0 表示不限（PAPER 四场景为 200）。

`outputType` / `memoryPolicy` / `contextPolicy` 不参与运行时行为选择，已标 `@Deprecated`，只作为声明标签保留。
`ScenarioFieldAudit` 在启动期打印 `12 used, 3 declared-unused`；新增字段必须同时接线或登记为待清理，否则启动失败。

启动期由 `AgentProfileConsistencyChecker` 校验 8 类引用：枚举覆盖、`allowedActions`、动作声明的工具组、
`allowedTools`、`answerPolicy`、`qualityPolicy`、`workflowStrategy`、`ask-tools`。任一不满足直接启动失败；
场景级校验带场景 id 与字段名，动作/配置级校验带动作 id 或配置项。

当前正式场景（10 个）：`MAIN_CHAT`、`MARKET_ANALYSIS`、`ROLEPLAY`、`INTERVIEWER`、
`PAPER_RESEARCH`、`PAPER_TRADER`、`PAPER_WAREHOUSE_ANALYST`、`PAPER_TRADE_EVALUATOR`、
`WORKSPACE_AUDIT`、`CONTRACT_REVIEW`。`ROLEPLAY` 与 `INTERVIEWER` 的 `maxToolCalls` 已从 0 修正为
1 / 4，见 `docs/场景接入指引.md` 的 `KNOWN_DIVERGENCE`。

## 场景声明与目录

- 声明实现 `AgentScenarioDeclaration`，由 Spring 自动收集；`smokeCaseId()` 必须对应
  `src/test/resources/agent-eval/cases/<id>.json`，由 `ScenarioDeclarationCoverageTest` 校验三向齐全。
- `GET /ai/agent/scenarios` 返回 10 行：id、预算、策略 id、是否有约束/规则、`smokeCaseId`；
  不返回约束与规则正文。该端点仅限本机/内网，无鉴权。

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

## 失败码与降级交付（V17）

`AgentFailureCode` 是终止原因的唯一契约；`AgentLoop` 同时写 `metrics.terminationReason`（历史字符串）
与 `metrics.failureCode`（枚举名），两者逐字一致，避免改变 papertrade 按 `"DECISION_ERROR"` 判断重试的行为。

| 大类 | 失败码 | 可降级 | 说明 |
| --- | --- | --- | --- |
| SUCCESS | `DECISION_FINISH` | 否 | 正常完成，`agent_run.failure_code` 为空 |
| MODEL | `DECISION_ERROR` | 是 | 结构化输出两次不合法，允许有界重试 |
| GUARD | `GUARD_PAUSED` | 是 | `LoopGuard` 命中重复动作 / 无新增观察 |
| BUDGET | `STEP_BUDGET` / `TOOL_BUDGET` / `TOKEN_BUDGET` / `DURATION_BUDGET` | 是 | 四类预算耗尽 |
| POLICY | `ACTION_NOT_ALLOWED` / `PREPARE_BLOCKED` | 否 | 动作未注册或执行日志拒绝准备 |
| APPROVAL | `APPROVAL_WAIT` | 否 | 等待人工批准，不能假装完成 |
| CONTROL | `CANCELLED` / `PAUSED_BY_SIGNAL` | 否 | 用户取消或运维暂停 |

V17 增加 `agent_run.failure_code`（可空）与 `agent_run.degraded`（默认 `false`）。
只有 `MAIN_CHAT` 的 6 种可降级失败会产出规则模板答复；`ACTION_NOT_ALLOWED`、`PREPARE_BLOCKED`、
`APPROVAL_WAIT`、`CANCELLED`、`PAUSED_BY_SIGNAL` 保持原来的报错/暂停行为。

- 降级答复由 `DegradedAnswerRenderer` 生成，不调用模型、不展开完整工具结果，最多三行。
- 降级回合仍写 `spring_ai_chat_memory`（短 USER + 降级 ASSISTANT），并补写 `agent_run.degraded=true`
  与 `output_summary`；下一轮会看到「上一轮未完成」这一事实。
- 守卫命中发布 `GUARDRAIL` Span：`metadata.rule`（`REPEAT_ACTION` / `NO_NEW_OBSERVATION`）、
  `metadata.actionId`、`metadata.scenario`、`metadata.failureCode`；不写指令原文。
- 指标：`agent.runtime.terminations{scenario,code}`、`agent.runtime.degraded{scenario,code}`、
  `agent.runtime.guardrail{scenario,rule}`。

排障 SQL：

```sql
-- 失败分布（看板同源；等待审批不是失败，不进入分布）
SELECT failure_code, count(*) FROM agent_run
WHERE failure_code IS NOT NULL AND created_at > now() - interval '7 days'
GROUP BY 1 ORDER BY 2 DESC;

-- 降级交付
SELECT count(*) FROM agent_run
WHERE degraded AND created_at > now() - interval '7 days';

-- 守卫命中
SELECT run_id, display_name, metadata->>'rule' AS rule, metadata->>'actionId' AS action
FROM agent_run_step WHERE step_type = 'GUARDRAIL'
ORDER BY sequence_no DESC LIMIT 20;
```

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
3. 从 Trace 区分 MODEL、TOOL、GUARDRAIL、APPROVAL（GUARDRAIL 已有发布点；EVALUATOR 目前仍只有枚举定义）。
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
- `agent.runtime.terminations{scenario,code}`：按失败码统计的终止分布。
- `agent.runtime.degraded{scenario,code}`：实际产出降级答复的回合数。
- `agent.runtime.guardrail{scenario,rule}`：守卫命中次数。

Run 结果 `metrics` 还包含：`runId`、`tokenUsage`、`promptTokens`、`completionTokens`、`modelName`、
`terminationReason`（`DECISION_FINISH / DECISION_ERROR / STEP_BUDGET / TOOL_BUDGET /
TOKEN_BUDGET / DURATION_BUDGET / GUARD_PAUSED / PREPARE_BLOCKED / APPROVAL_WAIT / CANCELLED /
PAUSED_BY_SIGNAL / ACTION_NOT_ALLOWED`）、`failureCode`（同值枚举名）、`degraded`（可空）、
`toolCalls`（真实工具调用数）、`actionCount`。

排障时同时核对数据库 Run/Step 与应用日志，不以单个公开 NDJSON 事件判断内部状态。

## 评测基线（当前 25 条）

```powershell
cd my-chat-server

# 跑全部用例并写报告
.\mvnw.cmd -Dtest=AgentEvalRunnerTest test

# baseline 闸门（默认 check）
.\mvnw.cmd -Dtest=AgentEvalBaselineTest test

# 人工确认 diff 后重新生成 baseline
.\mvnw.cmd -Dtest=AgentEvalBaselineTest "-Dagent.eval.updateBaseline=true" test
git diff -- src/test/resources/agent-eval/baseline.json
```

- 用例：`src/test/resources/agent-eval/cases/*.json`，格式见 `src/test/resources/agent-eval/README.md`。
- 报告：`target/agent-eval/report.md` 与 `report.json`，表前含终态 / 失败码 / 降级 / 守卫分布，明细含
  `failureCode`、`degraded`、`guardRules`。
- 覆盖：12 个 `AgentFailureCode`、2 条 `LoopGuard` 规则、8 个场景的最小正常路径，以及原有恢复 / 预算 / 审批冒烟。
- 6 条场景 smoke 只验证「该场景枚举下的最小循环」，不加载真实 Spring Profile 依赖；真实装配以启动期
  `AgentProfileConsistencyChecker` 与手工验收为准。
- baseline 只比较 `status / failureCode / steps / toolCalls / tokens / degraded`，不比较 `elapsedMs`；
  完整 80 条 L1/L2/L3 与真模型质量评测仍不在本期。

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
