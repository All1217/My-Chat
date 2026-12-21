# Agent 评估体系与看板使用指引

> 适用范围：本机/内网单用户环境（`/ai/agent/*` 无鉴权，勿暴露公网）。
> 入口：设置 → **Agent 运行与评估**（路由 `/settings/agent-monitor`）。
> 本次口径版本：`playbook-v1`、`score-review-v2`、`warehouse-quality-v1`、`main-chat-quality-v1`、`roleplay.recap@rp-eval-v2`。

## 1. 这套东西解决什么

- **运行看板**：回答「最近 Agent 跑得怎么样」——成功率、耗时、Token、失败根因、控制类/等待审批单列。
- **质量评估**：回答「成功的 Run / 角色会话质量如何，有没有未评估的盲区」——确定性质量全量 + 既有质量策略落账 + 按场景抽样 LLM judge + 角色会话复盘投影。
- **闭环**：回答「失败了怎么办」——失败自动建事故、同指纹合并、状态机、人工复核、转回归用例并在后续改动中重放。
- **不做**：自动改 Prompt/自动调参；失败不进入 LLM 打分（失败全量 0 token，靠确定性诊断）；角色扮演不新增 per-run LLM 评分（复用 `rp-eval-v2` 会话复盘）；不把内部诊断/原始输出暴露到公开时间线。

## 2. 口径速查（看板所有数字都按这里）

### 2.1 窗口与自然日

- 统计窗口统一为 **上海自然日** `[today-(days-1) 00:00, now]`，`days` 仅支持 `7` / `30`（其他值回落 7）。
- 运行事实、趋势、评估、事故、成本全部使用同一窗口；趋势按自然日分桶，`Σtrend == totals.runs`。
- 趋势分桶：`succeeded`=SUCCEEDED；`failed`=FAILED+BUDGET_EXHAUSTED；`paused`=PAUSED+WAITING_APPROVAL；`other`=CANCELLED/RUNNING 等。
- `generatedAt` 为服务端生成时间；无样本的率值一律返回 `null`，前端显示「—」而不是 0。

### 2.2 运行健康

| 指标 | 口径 |
|---|---|
| `successRate` | `SUCCEEDED / 终态数`；终态 = `SUCCEEDED + FAILED + CANCELLED + BUDGET_EXHAUSTED`；`successRateN` 是分母；`WAITING_APPROVAL`、`PAUSED` 不进分母 |
| `successRateCiLow/High` | 成功率 Wilson 95% 置信区间（n=0 时为 null） |
| `totals` | `runs / succeeded / failed / paused / waitingApproval / pendingApprovals` 保留旧字段；新增 `budgetExhausted / guardPaused / cancelled / pausedBySignal / unresolved`；`unresolved = 其他暂停 + waitingApproval` |
| `failed` Top | 异常终态 = `FAILED`、`BUDGET_EXHAUSTED`、`PAUSED + GUARD_PAUSED`；**排除控制类**（`CANCELLED`、`PAUSED_BY_SIGNAL`）与等待审批；按根因码聚合，最多 5 条 |
| 耗时 | 优先 `agent_run.elapsed_ms`（纯模型+工具耗时）；旧 Run 无该列时回退墙钟 `startedAt/createdAt → completedAt/updatedAt`；`durationBasis` 标 `ELAPSED / WALL_CLOCK / MIXED / NONE`；同时给出均值、P50、MAX |
| 步骤/工具 | 主口径 `actionSteps`（动作步数，`currentStep` 或 ACTION span 数）与 `toolCalls`（ACTION metadata `toolCalls` 之和）；`modelCalls`（MODEL span 数）；`spanCount`（全部 Span 数）；`steps` 兼容旧字段 = spanCount；`tools` 兼容旧字段 = TOOL span 数，仅用于调试 |
| Token | `totalTokens` 为生成 token 合计；`avgTokens` 按有值 Run 平均；评估消耗单列在 `evaluation.cost.evalTokens`，**不混入 Run token** |

> 失败码 `failureCode` 仍保持既有契约（`DECISION_ERROR` 等）；更细的失败归因（`failureDetailCode`、`finishRejections`、`originStepIndex`、`originAttempt`）只写入 Run metrics 与内部 Span，不改变既有失败码。

### 2.3 质量结论

| 结论 | 含义 |
|---|---|
| `PASS` | 达到当前定义口径（确定性无硬失败/软告警；或 judge 均分≥4 且最低分≥2 且证据可回验；或 score-review ≥80 且 pass=true；或角色复盘无关键问题） |
| `WARN` | 有告警但未到失败（命中守卫/软问题；judge 均分≥3 或 PASS 被证据/置信度降档；复核时优先看一下） |
| `FAIL` | 硬失败（确定性契约违约/无交付；judge 均分<3；score-review <80 或 pass=false；角色复盘知识接地≤2/引用边界问题/守卫命中） |
| `SKIPPED` | 未执行评估，**必须带 `skipReason`**（如 `NOT_SAMPLED` / `WEEKLY_CAP` / `SKIPPED_BUDGET` / `LLM_DISABLED` / `JUDGE_SUBMIT_FAILED` / 未解析到 write 路径 / 缺少 rubric 等） |
| `UNKNOWN` | 评估本身失败（如 judge 空内容/解析失败），带 `errorMessage`，默认进人工复核 |

- `passRate = PASS / (PASS+WARN+FAIL)`；**分母 `passRateN` 小于 `min-sample-for-rate`（默认 5）时返回 null**，看板显示「样本不足（n=…）」。
- 覆盖度口径：`eligible = evaluated + skipped + missing + evalFailed`（按对象键去重）；`missing` 表示窗口内有资格但没有任何台账的对象（如会话未复盘、记录缺失），场景卡会给出原因提示。
- 角色扮演（`ROLEPLAY`）是**会话级**质量：`unit=SESSION`，分母为窗口内有成功 Run 的会话数（`businessRef` 优先，其次 `conversationId`），评估来自会话复盘投影 `roleplay.recap@rp-eval-v2`；每 Run 只记确定性接地事实（知识命中/世界书命中/过滤数/引用数/守卫命中），**不摊分到单轮**。
- 一个对象有多个质量定义时（如 MAIN_CHAT 有质量环 + judge）：任意 PASS/WARN/FAIL 优先取最新，其次 UNKNOWN，最后 SKIPPED。

### 2.4 成本

- `generationTokens`：窗口内 Run 的 `total_tokens` 合计（含失败 Run）。
- `evalTokens`：窗口内评估台账中 `evaluator_type=LLM` 的 token 合计（确定性/RULE 为 0）。
- `evalTokenRatio = evalTokens / generationTokens`（生成=0 时为 0）。
- `weeklyEvalTokens / weeklyTokenBudget`：当前自然周（周一 00:00 起）已消耗的 LLM 评估 token 与周硬上限；超限后 LLM judge 一律写 `SKIPPED(SKIPPED_BUDGET)`，不报错。

### 2.5 告警与待办

- 告警 `alerts`：`BUDGET_EXCEEDED`（周评估 token 超限）、`EVAL_FAILED`（存在 UNKNOWN）、`INCIDENT_REPEAT`（未关闭事故重复≥2 次）、`INCIDENT_OPEN_OVER_7D`（未关闭超过 7 天）。
- 待办 `todo`：`REVIEW_PENDING`（待人工复核）、`INCIDENT_OPEN`（未关闭事故）、`EVAL_FAILED`（评估失败待处理）、`BUDGET_EXCEEDED`。前端「待我处理」按此渲染并可跳转。

## 3. 场景评估契约

来源：`ScenarioEvaluationContractRegistry`（代码常量，测试断言 10 个运行场景全部有契约；`MARKET_ANALYSIS` 暂未接入 Agent Run）。

| 场景 | 质量单位 | 适用定义 | LLM rubric | 采样/说明 |
|---|---|---|---|---|
| `MAIN_CHAT` | RUN | `run.quality.deterministic@1`、`run.quality.main-chat-loop@1`、`run.quality.main-chat@1` | `main-chat` judge | 写盘+criteria 触发质量环（生成期自修订，不是事后度量）；judge 10% 或上限 3/周随机抽检；未抽样/未写盘/缺 rubric 写 SKIPPED |
| `ROLEPLAY` | SESSION | `run.quality.deterministic@1`、`roleplay.recap@rp-eval-v2` | 无 | 会话结束全量复盘（`rp-eval-v2`）；每 Run 只记确定性接地事实；不新增 per-run LLM 评分 |
| `PAPER_WAREHOUSE_ANALYST` | RUN | `run.quality.deterministic@1`、`run.quality.warehouse@1` | `warehouse` judge | 成功 Run 全量 judge，上限 10/周；3 维 1–5 + 证据回验；缺独立金标只评过程合理性 |
| `PAPER_TRADER` | RUN | `run.quality.deterministic@1`、`run.quality.score-review@2` | `score-review`（既有策略） | 低量全评（结果来自现有 score-review，0–100 刻度）；审单为嵌套 Run，`businessRef=父 runId` |
| `PAPER_RESEARCH` | RUN | `run.quality.deterministic@1`、`run.quality.explicit-rubric@1` | `explicit-rubric`（业务 rubric） | 低量全评（业务传入 rubric）；记录 rubric 指纹与原始分/PASS-FAIL |
| `PAPER_TRADE_EVALUATOR` | RUN | `run.quality.deterministic@1` | 无 | 仅健康 + 确定性（阶段评估员结果/业绩指标 P2 投影） |
| `PAPER_TRADE_REVIEW` | RUN | `run.quality.deterministic@1` | 无 | 仅健康 + 确定性；审单结论随交易员父 Run 查看 |
| `INTERVIEWER` | RUN | `run.quality.deterministic@1`、`run.quality.score-review@2` | `score-review` | 样板场景：低量全评；AI 面试官处于展望阶段 |
| `CONTRACT_REVIEW` | RUN | `run.quality.deterministic@1` | 无 | 样板场景：仅健康 + 确定性；不建 LLM rubric，不进主线质量统计 |
| `WORKSPACE_AUDIT` | RUN | `run.quality.deterministic@1` | 无 | 样板场景：仅健康 + 确定性 |

> `MARKET_ANALYSIS` 当前不经 Agent Run 调度，暂未登记契约；若未来接入，需先在契约与 `EvalDefinitions` 中补齐并有测试通过。

### 3.1 确定性质量（全场景，0 token）

维度：`contract_passed`（动作输出契约是否 VIOLATED）、`guardrail_hit`（守卫命中）、`deliverable_present`（最终输出或成功动作观察非空）、`citation_valid`（有引用=1；ROLEPLAY 无引用=0；其他场景不适用=null）。`ROLEPLAY` 额外把每 Run 接地事实写入 `attributes.grounding`（`knowledgeHits/loreHits/filteredCount/citationsCount/guardrailHits`）。

### 3.2 既有质量策略落账

- `score-review`：`RubricAgentQualityPolicy` 用 0–100 刻度（锚点 0=完全不可用 / 60=基本可用但有明显缺口 / 80=达标 / 100=优秀；pass 必须与分数一致，<80 不得 pass），落 `run.quality.score-review@2`；`rubricVersion=score-review-v2`；记录 `qualityFeedback`（≤500）、`qualityEvaluatorModel`、`qualityPromptTokens/CompletionTokens/ElapsedMs`、rubric 的 SHA-256 前 16 位。
- `explicit-rubric`：业务传入 rubric，落 `run.quality.explicit-rubric@1`，`rubricVersion=explicit-rubric-v1`。
- 策略未执行/缺 rubric：仍写 `SKIPPED` 行 + 原因，避免「没有结论也没有原因」。
- 策略执行异常 fail-open：保留原 Run 结果，只写 `qualitySkipped=true` 与 `qualityError` 摘要。

### 3.3 主聊天质量环

- `ChatController` 在 `qualityLoop=true` 且未传 `criteria` 时补 `MainChatQualityPolicy.DEFAULT_RUBRIC`，修复 UI 链路 criteria 为空导致质量环永不运行的问题；`MainChatQualityPolicy` 本身「无 criteria 跳过」保持不变。
- 质量环结果写 `run.quality.main-chat-loop@1`（`evaluatorType=RULE`）：通过=PASS，未通过=FAIL；未触发（无 write 路径/非可改进任务/缺 rubric/预算不足）写 `SKIPPED` + 原因；执行异常写 `SKIPPED("质量环执行异常: …")`。
- 质量环是**生成期自我修订**，judge 是**事后抽样度量**，两者分列，不混为一个通过率。

### 3.4 LLM judge（WAREHOUSE / MAIN_CHAT）

- 目标装配（`EvaluationTargetAssembler`）：`场景+定义 + 用户目标（≤800 字） + 最终输出（≤1200 字） + 最近 5 个成功动作观察（每条 ≤600 字）+ 引用/契约/守卫命中`，总长按 `judge-input-max-tokens × 2` 字符截断；所有文本先脱敏（密钥掩码）。
- Rubric 维度（1–5 锚点）：
  - `warehouse`：`evidence_consistency`（证据一致性）、`analysis_completeness`（分析完整性）、`tier_reasonableness`（调级合理性），`rubricVersion=warehouse-quality-v1`。
  - `main-chat`：`goal_achieved`（目标达成）、`evidence_support`（证据支撑）、`instruction_following`（指令遵循），`rubricVersion=main-chat-quality-v1`。
- 证据回验（`AgentEvalEvidenceVerifier`）：每个维度的 `evidence[].quote` 必须能在目标材料中逐字找到（忽略空白/常见标点）；找不到标 `verified=false`；只要存在未验证证据 → `flags` 加 `EVIDENCE_UNVERIFIED`，且 PASS 降为 WARN；`confidence<0.5` 加 `LOW_CONFIDENCE` 且 PASS 降为 WARN。
- 判定：均分≥4 且最低分≥2 → PASS；均分≥3 且最低分≥1 → WARN；否则 FAIL（硬失败优先 FAIL）。
- 输出 JSON 经 `StructuredOutputRepairService` 修复一次；judge 失败写 `UNKNOWN` + `JUDGE_FAILED` + 人工复核，不拖垮 Run（异步任务标记 FAILED，供告警/待办发现）。
- 人工复核触发：WARN/FAIL/UNKNOWN、`EVIDENCE_UNVERIFIED`、`LOW_CONFIDENCE` 必进待复核；PASS 按 `review-sample-rate`（默认 10%）确定性抽检（`sampleReason=RANDOM_SAMPLE`）。

## 4. 定义、版本与迁移

- 迁移：`V53__agent_eval_definition_and_incident.sql`（`agent_eval_definition`、`agent_eval_incident` + 部分唯一索引、`agent_run.elapsed_ms/attempt_no`）；`V54__agent_eval_assessment.sql`（`agent_eval_assessment` 统一台账 + 唯一键 + 查询索引）。不改旧迁移；`V55` 预留给 P2（case/batch 等）。
- 定义事实源是代码目录 `EvalDefinitions`（`id = definitionKey@version`）；`AgentEvalDefinitionSeedRunner` 启动时幂等 upsert 到 `agent_eval_definition`，启用 active 定义并写 `activated_at`。看板定义目录只读展示（`GET /ai/agent/eval/definitions`）。
- **改口径流程**：不直接改旧 id 的语义；新增版本 id（如 `run.quality.main-chat@2`），在 `EvalDefinitions` 注册、更新契约与落账代码/测试；旧数据保留旧 `definitionId`，看板按定义分列。`rubricVersion`、`promptHash` 已写入台账，便于回溯判定依据。
- 评估台账（`agent_eval_assessment`）：
  - 唯一键 `(definition_id, subject_type, subject_id, source_type, source_id)`，同一来源重复写入为幂等 upsert（保留 ID/人工复核列与 `human_*`）。
  - 机评列（`verdict/score/dimensions/evidence/flags/attributes/...`）只由评估写入；人工复核只写 `human_verdict/human_score/human_note/reviewed_by/reviewed_at/review_status`，不覆盖机评。
  - `incident_id` 关联质量事故（judge/策略 FAIL 生成 `QUALITY_LOW`，同指纹合并）。
- 采样与预算（`agent.eval.*`）：
  - 失败全量诊断建事故（0 token）；确定性质量全量；`PAPER_WAREHOUSE_ANALYST` 成功 Run 全量 judge（≤10/周）；`MAIN_CHAT` 成功 Run 10% 抽样（≤3/周）；角色扮演不 per-run judge；`PAPER_TRADER/INTERVIEWER/PAPER_RESEARCH` 用既有策略全量落账；失败不走 LLM judge。
  - 周评估 token 硬上限（默认 100000）；超限写 `SKIPPED(SKIPPED_BUDGET)`。
  - `LLM_DISABLED`：关闭 `llm-enabled` 时 judge 定义写 `SKIPPED(LLM_DISABLED)`（确定性/策略落账不受影响）。

## 5. 失败诊断、事故与回归用例

### 5.1 根因（`FailurePlaybook`，`playbook-v1`）

- 决策类：`DECISION_PARSE`（解析/校验两次失败，含 `PLANNER_PARSE`/`PLANNER_VALIDATION` 尝试）、`DECISION_EMPTY`（决策器返回空）、`ROLEPLAY_FINISH_REJECTED`（未调用 roleplay 动作就 finish 被拒，带 `finishRejections`/`originAttempt`）、`MODEL_TRANSPORT`（超时/限流/连接类）。
- 守卫类：`GUARD_REPEAT_ACTION`、`GUARD_NO_NEW_OBSERVATION`。
- 预算类：`BUDGET_STEP`、`BUDGET_TOOL`、`BUDGET_TOKEN`、`BUDGET_DURATION`。
- 动作/审批类：`ACTION_NOT_ALLOWED`、`PREPARE_BLOCKED`、`APPROVAL_REJECTED`、`APPROVAL_EXPIRED`、`APPROVAL_PENDING`（等待审批，不算事故）。
- 质量类：`QUALITY_LOW`（质量评估 FAIL，`failureCode=QUALITY`）、`GROUNDING_LOW`（保留给角色接地/检索类，当前 P2）。
- 控制类：`CONTROL_CANCELLED`、`CONTROL_PAUSED`（暂停信号）——**不算事故**、不进失败 Top、不进待办。
- 未知：`UNKNOWN`（`UNKNOWN` 条目标题「未归因失败」；历史 Run 缺 Trace 时会标 `historicalLimited`）。

诊断只读派生：从 Run + Step + Approval 与错误文本确定性计算，不调模型、不写表；读取接口 `GET /ai/agent/monitor/runs/{runId}/diagnosis`。历史 Run 没有 MODEL/GUARDRAIL span 时按已知错误文案兜底，推不出记 `UNKNOWN`；`historicalLimited=true` 时前端提示「根因按错误文案推断」。

### 5.2 埋点（供诊断使用）

- **MODEL Span**：每次 Planner attempt 先 `RUNNING`；失败 attempt 的 `metadata` 写 `failureKind`（`PLANNER_PARSE` / `PLANNER_VALIDATION` / `MODEL_TRANSPORT`）与 `rawOutputPreview`（原文脱敏、≤500 字）；**成功 attempt 不保存原文**；`metadata` 带 `modelName`。原始输出只进内部 span metadata，不进公开时间线/日志。
- **GUARDRAIL Span**：守卫命中保留既有 `runId-guard-N`；finish 被拒新增 `runId-finish-reject-N`，`metadata` 含 `rule=FINISH_REJECTED`、`actionId`、`attemptStep`、`rejections`、`reason`、`failureCode`（终态时 `DECISION_ERROR`）。
- **ROLEPLAY 步骤**：`RoleplayReplyActionHandler` 把 Worker 的 `promptTokens/completionTokens/tokenUsage/modelName` 写入 step metadata（修复 Worker 漏计），并把 `roleplayGrounding`（知识命中/世界书命中/过滤数/引用）从 Run 上下文 metadata 转成 `groundingKnowledgeHits/groundingLoreHits/groundingFilteredCount/groundingCitationsCount/citations`；守卫命中写 `guardrailRule`。
- **Run**：`agent_run.elapsed_ms`（`metrics.elapsedMs`，纯模型+工具耗时）、`attempt_no`（场景任务级重试序号，来自请求参数 `attemptNo`）；`completeRun` 只写一次（质量策略不再二次 `completeRun`）。
- **失败评估钩子**：`DefaultAgentRuntime` 在 `applyQuality` 之后调用 `AgentRunEvaluationHook`（fail-open）：成功 → `RunQualityRecorder`；非成功 → `AgentEvalIncidentService.onRunTerminal`。评估/事故异常只告警，不影响 Run 终态与响应。
- 诊断脱敏边界：只返回错误摘要（脱敏截断 300 字）、失败 attempt 原始输出预览（脱敏截断 500 字，保留天数由 `raw-preview-retention-days` 规划，过期清理为 P2）、步骤/证据引用；不返回系统提示、完整工具结果、密钥。

### 5.3 事故状态机

```
OPEN ──► TRIAGED ──► REPRODUCED ──► FIXED ──► VERIFIED ──► CLOSED
  │          │            │            │           │           │
  ├──► WONTFIX（OPEN/TRIAGED/REPRODUCED/FIXED 可转）          │
  │          │            │            │           ├──► FIXED（回退）
  │          └──► FIXED（小问题可直接修复）        │
  └──────────── CLOSED / WONTFIX ──► OPEN（重开）  │
```

完整合法流转：`OPEN→{TRIAGED,WONTFIX}`、`TRIAGED→{REPRODUCED,FIXED,WONTFIX}`、`REPRODUCED→{FIXED,WONTFIX}`、`FIXED→{VERIFIED,WONTFIX}`、`VERIFIED→{CLOSED,FIXED}`、`CLOSED→{OPEN}`、`WONTFIX→{OPEN}`；`VERIFIED` 状态不能直接转 `WONTFIX`（要转回 `FIXED` 或关闭）。

- 自动建单：Run 终态为异常（非成功、非 `CANCELLED`、非 `PAUSED_BY_SIGNAL`、非 `WAITING_APPROVAL`）且诊断 `control=false`。
- 指纹：`scenario|failureCode|rootCauseCode|归一化错误前缀`（首行/冒号前截断、数字归一为 `N`、长度≤160，超长追加 SHA-256 前缀）；同指纹存在未关闭事故（`OPEN/TRIAGED/REPRODUCED/FIXED`）时**合并**：`occurrence_count+1`、`last_run_id/last_seen_at` 更新；部分唯一索引保证并发下只有一个未关闭单。`VERIFIED` 的旧单不参与合并（等待关闭/关闭后新问题开新单）。
- 同 Run 幂等：一个 Run 已有事故时直接返回旧单。
- 合法流转（非法跳转返回 `Result.fail` 并由前端提示）：`OPEN→{TRIAGED,WONTFIX}`、`TRIAGED→{REPRODUCED,FIXED,WONTFIX}`、`REPRODUCED→{FIXED,WONTFIX}`、`FIXED→{VERIFIED,WONTFIX}`、`VERIFIED→{CLOSED,FIXED}`、`CLOSED→{OPEN}`、`WONTFIX→{OPEN}`。转 `VERIFIED` 写 `verified_by/verified_at`；转 `CLOSED/WONTFIX` 写 `closed_at`；重开清 `closed_at`。
- 历史回填：`POST /ai/agent/eval/incidents/backfill?days=0`（0=用 `incident-backfill-days` 默认 7）：扫描窗口内非成功 Run，跳过控制类与已有事故的 Run，幂等补单/合并。

### 5.4 转回归用例（inbox → EvalHarness）

- 入口：事故台账或诊断抽屉「转回归用例」→ `POST /ai/agent/eval/incidents/{id}/to-case`。
- 行为：按根因生成 `EvalCase` JSON，写到 `agent.eval.inbox-dir`（默认 `target/agent-eval/inbox/`，即 `my-chat-server/target/agent-eval/inbox/incident-<id>.json`，相对服务端工作目录）；事故置 `case_ref=文件绝对路径`，`OPEN/TRIAGED → REPRODUCED`。
- 生成的用例字段：`id=incident-<incidentId>`、`scenario`、`layer="incident"`、`answerPolicy`、`runnable`、`actions`（取事故 Run 已执行动作，缺省 `["general"]`）、`stubTurns`、`expect`。
  - `ROLEPLAY_FINISH_REJECTED`：`answerPolicy=roleplay`、`actions=["roleplay"]`、4 轮 finish stub；`expect={status:FAILED, failureCode:DECISION_ERROR, terminationReason:DECISION_ERROR, guardRule:FINISH_REJECTED}`；`runnable=true`。
  - `DECISION_PARSE`：两轮 `raw="not-json-output"`；`expect={status:FAILED, failureCode:DECISION_ERROR, terminationReason:DECISION_ERROR}`；`runnable=true`。
  - 其他根因（如预算/守卫/空结果）：`runnable=false` 占位（保留期望失败码），待 P2 扩展可复现机制后转为可执行用例。
- `EvalHarness` 支持 `StubTurn.raw`（直接提供原始模型输出，优先于 `response`）与 `EvalCase.answerPolicy`（默认 `direct`，兼容既有 27 条基线）；`AgentEvalIncidentRegressionTest` 会自动读取 inbox 下所有 `.json`，跳过 `runnable=false`，逐条重放并断言 status/failureCode/terminationReason/guardRule；inbox 为空时测试标记 skipped 不报错。
- 运行回归：`cd my-chat-server; .\mvnw.cmd -o -Dtest=AgentEvalIncidentRegressionTest test`；基线：`-Dtest=AgentEvalRunnerTest,AgentEvalBaselineTest`。
- 修复验收：修完缺陷后，事故流转到 `VERIFIED`（需说明修复/回归结果）→ `CLOSED`；若用例持续失败则回到 `FIXED`。

## 6. 看板怎么用

### 6.1 页签 1「运行与评估」

1. 顶部：7/30 天、场景、刷新、生成时间。
2. 结论条（`MonitorVerdictBar`）：运行健康（成功率 + n + CI + 终态数）、质量（通过率 + n + 未评估/失败数）、闭环（待复核 + 未关事故）、成本（评估/生成比例 + 周预算进度）。
3. 待我处理（`MonitorTodoQueue`）：`evaluation.todo`，点击跳转对应页签/区域。
4. 场景质量卡（`MonitorScenarioQualityCard`）：按场景契约展示应评/已评/跳过/缺失、PASS/WARN/FAIL、通过率或「样本不足（n=…）」、采样说明、未评估原因。
5. 失败根因 Top（`MonitorFailureRootCard`）：根因标题/次数/场景/建议/回归用例；点击行 → 按该根因过滤明细并打开最近失败 Run 的抽屉。
6. 成本卡（`MonitorCostCard`）：生成 vs 评估 token、比例、周预算进度、Top 5 高 token Run（点击开抽屉）。
7. 运行明细表：时间、场景、业务对象、状态、质量（结论/分数/待复核；SKIPPED 原因 tooltip）、根因、耗时、Token、动作步·工具、审批、操作（查看诊断）；可按状态/根因/质量（`EVALUATED/PASS/WARN/FAIL/SKIPPED/UNKNOWN/UNASSESSED`）/复核（`PENDING/DONE/NONE`）筛选。
8. 折叠占位：离线评测导入/回放对比、锚点校准、模拟炒股与 RAG 业务投影（P2）。

### 6.2 页签 2「闭环与基线」

1. **事故台账**：未关闭优先；列：状态、根因（标题+码）、次数、场景、最近 Run/时间、caseRef、操作。可按状态/场景过滤；「回填近 7 天」幂等补历史事故。
   - 状态流转按钮按合法流转表提供；点击需二次确认并可填备注；`FIXED`/`VERIFIED` 备注建议写清修复/回归结果。
   - 「转回归用例」二次确认，成功后提示导出路径（`runnable=false` 会注明占位）；「诊断」打开 Run 抽屉。
2. **人工复核队列**：顶部显示待复核数、最久等待小时、已复核数、人工改判率；队列按最久等待排序。点击「复核」弹窗：展示机评结论/维度/证据/摘要 → 选 `PASS / FAIL / UNSURE` + 备注 + 标签 → 确认提交（只写 `human_*`，不覆盖机评）。PASS 的 10% 抽检也会出现在这里（`sampleReason=RANDOM_SAMPLE`）。
3. **定义目录**（只读）：显示全部定义的 `id/family/scenarioScope/status/version/rubric`（活动定义已激活）；每行可展开查看 rubric 维度锚点与指标刻度。
4. 锚点校准/离线导入/回放对比：折叠占位（P2）。

### 6.3 Run 诊断抽屉

- 打开时并行加载 `GET /runs/{runId}`（公开时间线 + 审批）与 `GET /runs/{runId}/diagnosis`（诊断 + 事故 + 评估 + 业务关联 + 输入/输出摘要）。
- 结构：结论头（状态/场景/业务引用/耗时/Token/尝试序号/质量结论）→ 输入/输出摘要 → 失败诊断卡（根因/解释/建议/出错位置/attempt 列表与 `rawOutputPreview`/证据/复现提示/事故状态与操作；控制类显示「控制类/等待审批，不计入事故」；成功 Run 显示「运行成功，无失败诊断」）→ 质量卡（机评 + 人工复核；ROLEPLAY 会话复盘单独展示，每 Run 接地事实在确定性评估 `attributes.grounding`）→ 业务卡（`links` 路由跳转 + `businessSummary`）→ 时间线（类型筛选 + 仅失败；公开时间线**不展示** `rawOutputPreview`）→ 审批。
- 只读边界：审批通过/拒绝、Run 取消/恢复不在本页操作；可做的操作仅：事故状态流转、转回归用例、人工复核（均需确认）。

## 7. 运营节奏

### 每周（20–30 分钟）

1. 打开看板 7 天：先看结论条与告警；成本是否接近周预算（评估 token 是否异常增长）。
2. 处理「待我处理」：清空待复核队列（PASS/FAIL/UNSURE + 备注）；处理新事故：`TRIAGED` → 判根因 → 能复现的「转回归用例」（`REPRODUCED`）→ 修复后 `FIXED` → 回归通过 `VERIFIED` → `CLOSED`。
3. 看失败根因 Top：同根因重复出现 ≥2 次优先处理；看是否已有回归用例覆盖。
4. 看场景质量卡：通过率是否下降、跳过原因是否异常（如 `SKIPPED_BUDGET` 说明预算该调或采样过宽；`WEEKLY_CAP` 说明该场景 judge 需求超过上限）；样本不足时不要下结论，先累计样本。
5. 看缺失（`missing`）：如 ROLEPLAY 会议未结束/未提交复盘、MAIN_CHAT 未触发质量环；必要时补样本或检查配置。

### 每月（1 小时）

1. 复查定义与口径：`score-review-v2`、`warehouse-quality-v1`、`main-chat-quality-v1` 的锚点是否仍符合业务；需要变更时新增版本 id 而不是改旧 id。
2. 抽查人工复核改判率：偏高说明 rubric/提示/证据回验需要校准；把典型改判写成反例或新维度（P2 锚点校准）。
3. 检查成本：评估 token 占生成 token 比例；必要时调 `weekly-token-budget`、`main-chat-rate`、`warehouse-max-per-week`。
4. 清理/归档 `target/agent-eval/inbox` 中已修复用例；确认 `AgentEvalIncidentRegressionTest` 在 CI/本地通过。
5. 确认历史回填：新环境或长时间停机后执行一次「回填近 7 天」。

## 8. 配置项（`application.yaml` → `agent.eval`）

| 配置 | 默认 | 说明 |
|---|---|---|
| `enabled` | `true` | 总开关；false 时评估/事故/投影全部短路（旧监控口径与运行路径不变） |
| `llm-enabled` | `true` | 是否允许 LLM judge；false 时 judge 定义写 `SKIPPED(LLM_DISABLED)` |
| `raw-preview-enabled` | `true` | 是否允许保存失败 attempt 原始输出预览（仅诊断接口可见） |
| `raw-preview-max-chars` | `500` | 预览最大字符数（当前实现固定 500，配置项留作后续接入） |
| `raw-preview-retention-days` | `14` | 预览保留天数（过期清空为 P2） |
| `judge-model` | `""` | judge 模型 id；空表示复用 `agentWorkflowChatClient`；配置不可用时回落默认客户端并告警 |
| `judge-input-max-tokens` | `4000` | judge 输入目标 token 估算上限（按 ×2 字符截断） |
| `weekly-token-budget` | `100000` | 周评估 token 硬上限；超限写 `SKIPPED(SKIPPED_BUDGET)` |
| `min-sample-for-rate` | `5` | 低于该样本数不展示比率（`passRate=null`），只展示计数 |
| `review-sample-rate` | `0.1` | PASS 样本人工抽检比例（0=不抽检） |
| `warehouse-max-per-week` | `10` | 票仓分析每周 judge 上限 |
| `main-chat-max-per-week` | `3` | 主聊天每周 judge 上限 |
| `main-chat-rate` | `0.1` | 主聊天 judge 抽样比例 |
| `papertrade-max-per-week` | `5` | 模拟炒股质检类 judge 上限（当前策略全量落账，保留给 P2 抽样） |
| `inbox-dir` | `target/agent-eval/inbox` | 事故转回归用例导出目录（相对服务端工作目录） |
| `incident-backfill-days` | `7` | 回填默认窗口 |

## 9. 新增场景/评估族接入步骤

1. 在 `AgentScenarioId` / `AgentScenarioDeclaration` 声明场景，并在 `ScenarioEvaluationContractRegistry` 登记契约（单位、定义、采样、说明）；`ScenarioEvaluationContractRegistryTest` 要求每个场景有契约、定义存在且至少被一个契约引用。
2. 在 `EvalDefinitions` 增加定义（新 `definitionKey@version`，`active=true`）；如需 LLM rubric，在 `AgentEvalRubric` 增加维度/锚点/系统提示规则，并在 `AgentEvalJudgeJobHandler`/`RunQualityRecorder` 接入采样与入队；`AgentEvalDefinitionSeedRunner` 会在启动时自动写入 DB。
3. 产出评估：复用 `AgentEvalAssessmentService.record`（按唯一来源幂等）；失败/质量事故复用 `AgentEvalIncidentService`；如需业务投影（如角色会话复盘）用独立 Projector 幂等写台账，不修改原业务事实表。
4. 业务关联：实现 `EvaluationLinkResolver`（`scenarios/links/taskGrouping/businessSummary`），返回前端路由与业务摘要；`EvaluationLinkResolverTest` 补充断言。
5. 看板：场景质量卡按契约自动出现（无需改前端枚举）；如新增定义族/筛选值，在 `AgentEvalController`/`AgentMonitorService` 增补接口并更新前端类型。
6. 测试：至少覆盖「契约/定义一致性」「评估落账与人工复核」「诊断/事故」「失败回归或基线用例」，并跑 `.\mvnw.cmd test` 与 `npm run build`。

## 10. 排障

| 现象 | 排查 |
|---|---|
| 评估台账为空 / 质量卡「未评估」 | `agent.eval.enabled` 是否 true；是否在窗口内；成功 Run 才有确定性/策略/judge（失败只建事故）；`llm-enabled=false` 或周预算超限会写 `SKIPPED`；查看场景卡 `skipReasons` |
| judge 一直 `SKIPPED` | `judge-model` 不可用会回落默认客户端；若 `LLM_DISABLED`/`SKIPPED_BUDGET`/`WEEKLY_CAP`/`NOT_SAMPLED` 看 `skipReason`；确认 `async_job` 有 `agent_eval_judge` 任务 |
| 事故没生成 | Run 是 `CANCELLED`/`PAUSED_BY_SIGNAL`/`WAITING_APPROVAL`（控制类/等待审批不建单）；或历史 Run 未回填（用「回填近 7 天」）；或 `enabled=false` |
| 事故没合并而是新开 | 指纹包含归一化错误前缀；错误文案变了会新开单；已 `VERIFIED`/`CLOSED` 的旧单不参与合并 |
| 诊断 attempts 没有 `rawOutputPreview` | 成功 attempt 不存原文；历史 Run 无 MODEL span；或该 attempt 的异常在响应前未产生输出；`raw-preview-enabled` 仅诊断可见 |
| 角色会话复盘没出现在质量卡 | 复盘投影在 `RoleplayEvaluationService.persist` 成功后 best-effort 执行；旧复盘数据未重新触发投影；窗口内需有成功 ROLEPLAY Run 作为会话分母 |
| 主聊天质量环一直未运行 | 需 `qualityLoop=true` 且任务可改进（写文件等）；服务端已补默认 rubric；检查 token 预算/风险语义拦截；`run.quality.main-chat-loop@1` 会写 SKIPPED 原因 |
| 转回归用例后 `AgentEvalIncidentRegressionTest` 仍 skipped | inbox 目录相对服务端工作目录（`my-chat-server/target/agent-eval/inbox`）；用 `-Dagent.eval.inbox=绝对路径` 可覆盖；`runnable=false` 的占位用例会跳过重放 |
| 成本显示评估 token 偏高 | judge 输入截断/采样上限/周预算；看 `evaluation.cost.topRuns` 与 `weeklyEvalTokens`；`evalTokens` 只统计 `evaluator_type=LLM` |

## 11. 本轮边界与后续（P2 未做）

已完成（P0+P1）：事故台账 + 状态机 + 转用例/回填、失败诊断与埋点（MODEL/GUARDRAIL/ROLEPLAY grounding/Run elapsed/attempt）、统一评估台账（确定性 + 策略 + 抽样 judge + 人工复核 + 角色复盘投影）、场景契约与定义版本化（V53/V54）、看板信息架构（两页签 + 诊断抽屉）、指标口径统一、inbox 回归重放、文档。

明确延后到下一轮（P2）：

- `V55` 评估用例/批次表、离线用例导入与回放对比、锚点校准；`paper.performance/replay/evaluator` 与 `rag.retrieval` 业务投影；失败案例自动收集到 case 库（当前仅事故手动转用例，且仅部分根因 `runnable=true`）。
- 手动重评估端点（`POST /ai/agent/monitor/runs/{runId}/evaluate` 需要原始请求/结果，当前未持久化完整请求，暂不做；重评估可通过重跑场景或补偿任务实现）。
- 告警通道（邮件/Webhook）、成本按场景/模型拆分、04:00 定时巡检、原始输出预览过期清理。
- 角色会话复盘投影的 per-run grounding 事件级关联（当前用 Run 上下文 metadata JSON 传递，不改事件表）。

## 12. 验证命令

```powershell
# 后端
cd my-chat-server
.\mvnw.cmd -o test
# 评估/事故/诊断相关定向测试
.\mvnw.cmd -o -Dtest="AgentEval*Test,AgentFailureDiagnosisServiceTest,RunQualityRecorderTest,AgentLoopFinishRejectionTest,StructuredDecisionEngineFailureTest,ScenarioEvaluationContractRegistryTest,EvaluationLinkResolverTest,RoleplayReplyActionHandlerTest,MainChatQualityLoopCriteriaTest,AgentMonitorServiceTest" test

# 离线基线 + 事故回归（inbox 为空时 regression 跳过）
.\mvnw.cmd -o -Dtest="AgentEvalRunnerTest,AgentEvalBaselineTest,AgentEvalIncidentRegressionTest" test

# 前端
cd my-chat-vue3
npm run build
```
