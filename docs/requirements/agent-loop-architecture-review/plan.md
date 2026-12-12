# Agent 循环架构评估与重构方案

- **类别**：探索性需求
- **分类判据**：命中判别树 Gate 2——用户要的是「架构是否合理、要不要重构」的判断，产出物是带证据的结论；即便结论可能落到代码改动，此刻需要先要决策依据。
- **状态**：已按 P0/P1/P3/P4 实施（2026-12-12），P2 与 P4 预算部分待做
- **评估对象**：`ChatTurnPipeline`（回合管道）+ `AgentRuntime` / `AgentLoop`（决策循环）+ `StructuredDecisionEngine`（decideNext）+ 质量环
- **关联需求文档**：`requirements.html`
- **证据基线**：2026-12-12 工作区，git HEAD `bec50d8`

> 本计划产出决策依据与重构路径，**不产出可直接合并的实现代码**。

## 0. 实施状态（2026-12-12）

| 阶段 | 状态 | 落地内容 |
|---|---|---|
| P0 删空抽象 | ✅ 完成 | 删除 `ChainStrategy` / `RoutingStrategy` / `EvaluatorOptimizerStrategy`，只留 `OrchestratorWorkersStrategy`；5 个场景声明的 `workflowStrategy` 统一为 `orchestrator-workers` |
| P1 Loop 内核收口 | ✅ 完成 | 新增 `RunState` / `Termination` / `TerminationPolicy` / `UsageLedger`；`getFailureCode().status()` 统一状态推导；`run()` 6 行、单出口，token 只在「决策入账 + 动作入账」两处累加；回放步骤不再重复累计工具次数 |
| P2 轨迹单一事实源 | ⏸ 未做 | 步骤元数据不带工具入参，质量环要取 write path 仍需 `WritePathExtractor.fromToolEvents`；半途改造会同时保留两条事实源，故整体延后 |
| P3 决策器瘦身 | ✅ 完成 | `ContextPlanner` 承接 legacy/shadow/working-set、token 账本与降级；`StructuredDecisionEngine` 495 → 327 行 |
| P4 评估归位 | ◐ 部分 | 质量环每轮发布 `EVALUATOR` Span，落 `agent_run_step`；仍未受 `agent.budget` 约束、未计入 `agent.runtime.*` |
| P5 成本与流式 | ⏸ 未做 | 按计划属可选项 |

> 与计划原判据的偏差（已决策）：
> 1. `run()` 达标（6 行、单 `return`），但终止判断集中在 `iterate()`，仍有多个 `return`——每个 `return` 只构造 `Termination`、不再记账，故保留。
> 2. `workflowStrategy` 未标 `@Deprecated`：它仍是启动期 `AgentProfileConsistencyChecker` 校验项，标废需同步改 `ScenarioFieldAudit` 统计，收益不足。
> 3. `StructuredDecisionEngine` 327 行 > 计划 250 行：`maxSteps` 收敛后若无 prompt 模板外置则无法再降；prompt 外置留作后续。
> 4. **监听器异常隔离未做**：审查发现「只吞 onRunStarted 异常」会让后续 trace 撞外键、被误判成 `DECISION_ERROR`（paper 侧会当成可重试的模型错误），并可能截断 checkpoint。正确做法是新增 `PERSISTENCE_ERROR` 失败码 + 测试，本轮按「行为等价」原则回退，保持原上抛语义，留作后续单独立项。

> **未确认假设**（以下字段本应追问，按假设处理；凡依赖它们的结论需在确认后复核）
>
> | 字段 | 采用的假设 | 影响面 |
> |---|---|---|
> | 交付形态 | 只要一份评估报告 + 可执行的重构路径，本轮不改代码 | 若用户实际想要「顺手改掉」，需追加实施授权 |
> | 决策截止时间 / 时间盒 | 假设 2–3 周窗口，按阶段独立可发布 | 决定 P0–P4 是串行做完还是只做 P0–P2 |
> | 是否允许内部新增抽象 | 允许（`RunState`、`ContextPlanner` 等内部类型），不新增第三方依赖 | 若禁止新增类型，P1/P3 只能做方法级拆分，收益打对折 |
> | 回归红线 | 主聊天零回归；paper 五条链路可小改，但 `terminationReason` 字符串必须保持逐字不变 | 决定 P1 能否直接改终止契约 |

## 1. 问题陈述

项目接下来要投的四件事（Scenario Engine / Evaluation / Memory / Replay，见 `docs/产品定位与技术方向.md` §3.1）全部压在同一个 agent 运行时上。现在的循环是 2026-11 从「单场景编排」长成「多场景 Runtime」的，中间经历过 working-set 上下文、artifact 证据层、审批、失败码、质量环五轮追加。

要回答的问题：**这套循环的骨架还撑不撑得住下一步？要重构，还是继续局部加？**

**成功判据**：报告能给出三个可判定的答案——① 现有循环能否承载四项 P0，不能的话卡在哪一层；② 哪些问题是「实现细节可局部改」，哪些是「边界错了必须动骨架」；③ 若重构，第一刀切在哪、切完用什么命令证明没退化。

## 2. 范围

**覆盖**

- `service/agent/pipeline/`：`ChatTurnPipeline` 六阶段、`ChatTurnContext`、`ChatTurnFinalizer`
- `agent/runtime/`：`AgentLoop`、`DefaultAgentRuntime`、`WorkflowStrategy` 四实现、`StructuredDecisionEngine`、`LoopGuard`、`AnswerPolicy`
- `agent/persistence/`：`PersistentAgentRunListener`、`AgentRunRepository`（只评估职责边界，不改 SQL）
- 质量环：`QualityLoopStage` + `AgentEvaluatorOptimizerService` + `AgentQualityPolicy`（三处的关系）
- 上下文/记忆三处装配：`MainChatContextAssembler`、`WorkingMemoryAssembler`、`StructuredDecisionEngine#memoryView`
- 配置：`application.yaml` 的 `agent.budget / agent.memory / agent.context` 三段

**明确不做**

- 不评估 RAG 检索质量、不评估 papertrade 业务逻辑正确性
- 不重写 16 个 `ActionHandler`，不改 NDJSON 事件协议，不改前端
- 不引入 LangGraph / Spring AI Alibaba 图引擎（`docs/产品定位与技术方向.md` §4 已把此类列为「借」而非「做」）
- 不做多角色编排（对手/教练/评估者）——那是产品 P0，不在本次重构范围
- 不评估模型选型与 prompt 文案好坏（只评估 prompt 的**归属位置**是否合理）

## 3. 评估口径：什么算「架构合理」

不用主观标准，用四条可检验的判据。每条给出「不合理」的具体形态，便于逐条对照取证。

| # | 判据 | 不合理的形态 |
|---|---|---|
| C1 | **职责边界**：一个类只回答一个问题 | 决策器里出现上下文装配；回合管道里出现 agent 循环 |
| C2 | **单一事实源**：同一条执行轨迹只有一处权威表示 | 同一步骤被写 3–4 次，任一处置信都要靠「重建/反推」 |
| C3 | **可预算**：成本与终止条件是一等公民 | 退出路径手工记账；调用次数无上限维度 |
| C4 | **可演进**：加一个场景/能力不改内核 | 新增维度只能往内核里加 if 或加字段 |

## 4. 结论

### 4.1 总判断

**方向对，实现开始变形。需要一次「收口型重构」（约 2–3 周、四刀），不需要推倒重来。**

推倒重来的理由不成立：骨架的三个关键决定都站得住（见 4.2）。继续局部加的理由也不成立：四项 P0 都会撞在同一批边界错误上（见 4.3 的 P0 级问题），越晚收口，Scenario Engine 越会往 Runtime 里长分支——而「新增场景只加 package，不在 AgentRuntime 里加分支」正是 `docs/产品定位与技术方向.md` §3.1 定的分水岭。

### 4.2 站得住的部分（重构时保留）

| # | 决定 | 证据 | 为什么值得留 |
|---|---|---|---|
| G1 | 回合阶段化 | `ChatTurnPipeline` 用构造器注入的显式列表定序（`ChatTurnPipeline.java:43-49`），注释写明「加长流程 = 新 Stage + 列表插一行」 | 阶段可单独测（`ChatTurnPipelineTest`/`ChatTurnPipelineFlowTest`），加需求不用改主流程 |
| G2 | 场景声明与运行时解耦 | `agent/scenario/` 下 10 个声明类；`DefaultAgentRuntime` 里没有任何 `switch (scenarioId)` | 这是「平台 vs 三个 demo」的分水岭，已经做到 |
| G3 | 动作注册表 + 白名单 | `ActionRegistry` 动态注册，`AgentLoop#requireAllowedAction` 双重校验（`AgentLoop.java:232-237`） | 加业务动作不动内核，安全边界清晰 |
| G4 | 治理面完整度 | `LoopGuard` 两类规则、`ActionExecutionJournal` 幂等、审批、12 个失败码、降级答复 | 个人项目里少见的完备度；Evaluation/Replay 可以直接架在这套治理面上 |
| G5 | 循环有真实单测 | `AgentLoopTest` / `AgentLoopTokenAccountingTest` / `AgentLoopBudgetFallbackTest` / `AgentLoopToolApprovalTest` / `AgentLoopGuardTraceTest` / `DefaultAgentRuntimeResumeTest` 等；全仓 147 个测试类 | 重构的安全网已经有了，这是「敢重构」的前提而不是「不必重构」的理由 |

### 4.3 必须处理的问题（按严重度）

P0 = 挡住产品 P0 目标，必须重构；P1 = 会造成正确性/成本问题，应重构；P2 = 可顺手清理。

#### P0-1　四种 WorkflowStrategy 是同义标签，策略维度不存在

`ChainStrategy` / `RoutingStrategy` / `EvaluatorOptimizerStrategy` / `OrchestratorWorkersStrategy` 全部 `extends AbstractLoopStrategy`，唯一差异是 `id()` 返回的字符串；`AbstractLoopStrategy` 直接 `loop.run(request, profile, decisionEngine)`（`AbstractLoopStrategy.java:24-33`）。

影响：`AgentScenarioProfile.workflowStrategy()` 这个字段选谁都一样。文档里「四种策略」是名义的。Scenario Engine 要做「阶段流转 / 多角色 turn-taking」时，会以为已有扩展点，实际是空的——最后仍然改进 `AgentLoop`。

#### P0-2　质量环在 Runtime 之外，绕开了 Run / 预算 / 指标

`QualityLoopStage` 拿 `ChatClientProfileFactory` 现造客户端，调 `AgentEvaluatorOptimizerService`（`QualityLoopStage.java:92-134`），后者自己 `for` 循环「生成→读盘→规则→模型评价」（`AgentEvaluatorOptimizerService.java:105-170`）。这一整段不产生 `agent_run` / `agent_run_step`，不受 `agent.budget` 约束，不进 `agent.runtime.*` 指标，不进 trace 时间线（只是自己发 `PublicProgressEvent`）。

同时 Runtime 内的 `qualityPolicy` 对主聊天是 `NoopAgentQualityPolicy("main-chat")`（`AgentRuntimeConfiguration.java:21-25`，注释自认「主聊天质量环仍由管道阶段执行」）。

影响：**质量能力有两个家**。产品的 P0 之一就是 Evaluation Engine——把它建在绕开 Runtime 的那条支线上，等于给评估引擎一个没有 Run 语义、没有预算、没有轨迹的底座。而且质量环要靠 `WritePathExtractor.fromToolEvents(ctx.getAccumulated())` 从 NDJSON 事件里正则反推「刚才写了哪个文件」（`QualityLoopStage.java:93`），是下文 P0-3 的直接症状。

#### P0-3　同一条轨迹有 4 份表示，谁是事实源没有收敛

| 表示 | 写入点 | 用途 |
|---|---|---|
| `List<AgentStepResult> steps` | `AgentLoop` 局部变量 | 循环内判断、`AnswerPolicy` 取兜底答复 |
| `agent_run` / `agent_run_step` | `PersistentAgentRunListener`（观察者） | resume checkpoint、监控页、排障 |
| `RunWorkingMemory.recentSteps` | `WorkingMemoryAssembler` 投影 | 下一步 planner 的上下文 |
| `ctx.accumulated`（NDJSON 事件） | `ChatTurnEmitter` | `chat_assistant_turns` 时间线回放、质量环反推路径 |

resume 时从 DB checkpoint 重建 `steps`（`DefaultAgentRuntime.java:53-63`）；工作集为空时从 `steps` 重建 recent（`StructuredDecisionEngine.java:296-299`）；质量环从 `accumulated` 反推文件路径。三处「重建」都是同一件事的不同写法。

影响：Replay 要做「面向用户的复盘、对比与改进建议」，第一件事就是「哪条轨迹可信」。现在答案取决于你问哪个组件。

#### P0-4　决策器承担了上下文装配与预算记账

`StructuredDecisionEngine` 495 行，`decide()` 只占 31 行（`114-144`），其余是：`memoryView` 在 legacy / shadow / working-set 三态间选择（`252-286`）、工作集装配与降级（`289-311`）、resume 后重建 recent（`314-326`）、token 账本拼装（`351-394`）、`budgetGuidance` 提示（`206-234`）、recall / artifact 提示注入（`194-203`）。

它是全仓 churn 第一名：近 60 天改 23 次（第二名的 `PaperResearchService` 是 14 次）。

影响：判据 C1 直接不成立。更麻烦的是它和 `MainChatContextAssembler`（340 行）构成**两套并行的上下文开关**，预算口径还不一致：

```yaml
agent.memory.mode: working-set          # 作用于决策器内 memoryView
  scenario-budgets: MAIN_CHAT: 8000     # 字符
agent.context.mode: working-set         # 作用于 MainChatContextAssembler
  scenario-budgets: MAIN_CHAT: 24000    # token
```

`application.yaml:245-246` 的注释留下了调参痕迹：「实测耗尽 6 步预算后整轮失败，只放大主聊天」——这正是两套口径分别调、调到最后一轮失败的直接证据。`docs/agent-context-governance.md` §1 写的「单一预算事实源」在代码里没有兑现。

#### P1-1　`AgentLoop.run` 单一 130 行方法、10 个出口、手工记账

`run()` 主体在 `AgentLoop.java:101-205`。每个 `return` 前都要手工 `totals.add(plannerUsage[0], plannerUsage[1], plannerModel[0])`，共 8 处（123/129/135/143/155/163/171/177 行）。状态是 4 个可变局部变量（`steps`、`decisions`、`toolCalls`、`totals`）在 6 个私有方法间传递。

判据 C3 不成立：新增一个出口（比如「上下文预算不足」）而忘加一行记账，编译不报错、单测可能也不报错。`AgentLoopTokenAccountingTest` 的存在说明这件事已经被咬过一次。

#### P1-2　每回合的模型调用次数没有上限维度

`MAIN_CHAT` 是 `maxSteps=6`、`maxToolCalls=8`（`MainChatScenario.java:20-21`），而每个动作内部**还会再调一次模型**（`FileActionHandler` → `ProfileToolCapability.execute`；`RetrieveKbActionHandler` 直接 `ragChatClient...call()`）。所以一轮最坏是 6×(planner+worker)=12 次；质量环再叠最多 3×(生成+评价)=6 次，合计约 18 次模型调用。

预算里只有 `maxDurationMs` 和 `maxTokens`（且 `enforce-tokens: false` 只记不熔断），没有「模型调用次数」这个维度。`maxToolCalls` 实际按**动作步数**计（`AgentLoop.java:195`，文档 §Profile 配置也承认两者语义不同）。

#### P1-3　同步批处理内核 + 流式传输外壳不匹配

`OrchestrateStage` 用 `Mono.fromCallable(...).subscribeOn(boundedElastic)` 把阻塞循环整段包住（`OrchestrateStage.java:61-62`）；`StreamFinalAnswerStage` 拿到结果后一次性 `emitTextDelta(ctx, output)`（`StreamFinalAnswerStage.java:26-33`）；agent 侧所有模型调用都是 `.call()`，全仓 agent 代码没有一处 `.stream()`。

所以 NDJSON 里只有 route / step 是「流」的，正文不是。首字延迟 = 整个循环 + 质量环的耗时。`docs/my-chat项目介绍.md` 讲的那套「边收边画」只对进度成立。

#### P1-4　Run 由观察者隐式创建，持久化异常直接打断对话

`agent_run` 不是在 Runtime 里显式创建的，而是 `PersistentAgentRunListener.onRunStarted` 里 `createIfAbsent`（`PersistentAgentRunListener.java:38-44`）。`AgentLoop` 通知监听器时没有 try/catch（`AgentLoop.java:354-366`）。

影响：DB 抖动 / 单步写入失败 = 整个对话回合失败。降级路径只覆盖「Runtime 返回非成功终态」，不覆盖「持久化抛异常」。另外监听器用进程内 `ConcurrentHashMap` 保存未完成 run 的步骤列表（`26-27`），run 未正常收尾就是泄漏面。

#### P1-5　元数据是字符串键的自由 map，跨五层传递

token 账本、`toolCalls`、`modelName`、`degraded`、`outputContract` 全塞 `Map<String,Object>`，靠 `number(step.metadata().get("toolCalls"))` 这类读取跨层传递（`AgentLoop.java:339-351`）。`RetrieveKbActionHandler` 把一次 LLM 调用记成 `toolCalls=1` + `toolName="knowledge-retrieval"`（`62-63`）。终止原因同时写历史字符串和枚举名两份（`AgentLoop.java:333-334`）。

影响：字段名改掉不会编译失败；只有跑评测或翻监控页才会发现。

#### P1-6　`bestObservation` 把证据层动作 id 硬编码进循环

`AgentLoop.java:208-229` 里硬编码跳过 `"recall"` / `"read_artifact"` / `"search_evidence"`。这是 context/artifact 层的知识漏进了 runtime。

#### P2-1　Profile 在变胖，且用审计器兜底

`AgentScenarioProfile` 15 个字段、3 个 `@Deprecated` 标签字段（`84-110`）、3 个兼容构造器（`24-55`），外加 `ScenarioFieldAudit` 在启动期打印「12 used, 3 declared-unused」。

「声明了没接线、靠启动审计发现」这个模式本身说明：字段只增不减，没有删除机制。

#### P2-2　`AgentRunRepository` 是 595 行的聚合仓库

20 个 public 方法横跨 run 生命周期、step、approval、checkpoint、trace、search（`AgentRunRepository.java`）。当前可接受，但 P0-2 把质量环纳入后会更胖，建议同期按 run / step / approval 切三块。

#### P2-3　预算语义对场景作者不直观

`RoleplayScenario.java:23-24` 留着注释：「原 0 会让动作后必然超预算，动作路径到不了 finish」。`maxToolCalls=0` 挡住的是「动作之后无法 finish」这件事，作者很难预期。

### 4.4 回答「需不需要重构」

| 若不做 | 6 个月后会发生什么 |
|---|---|
| Scenario Engine | 阶段流转 / 多角色只能往 `AgentLoop` 里加 if，因为 `WorkflowStrategy` 是空的 |
| Evaluation | 要么继续用绕开 Run 的质量环（没有轨迹、没有预算、没有指标），要么重写一遍 |
| Replay | 面对 4 份轨迹，先花两周决定信哪个 |
| 成本 | 一轮 18 次模型调用没有上限维度，只能靠 `maxDurationMs` 兜 |

**结论：需要重构，四刀，按 P0→P1 顺序。** 不建议推倒重来——G1–G5 这五项是资产，重来会用两周换回同样的东西。

## 5. 目标结构

```text
ChatTurnPipeline（不变：6 阶段，显式定序）
  └─ OrchestrateStage
       └─ AgentRuntime
            ├─ RunState（唯一轨迹事实源：steps / usage / termination / artifacts）
            ├─ StepExecutor（决策 → 守卫 → 审批 → 执行 → 契约，单出口）
            ├─ TerminationPolicy（预算/取消/守卫/完成统一裁决，出一份终态）
            └─ RunHandler 链（持久化 · 轨迹投影 · 指标 · trace；异常隔离，不打断主流程）
                 ├─ PersistentRunHandler   → agent_run / agent_run_step（投影）
                 ├─ TrajectoryProjector    → NDJSON/时间线/Replay（投影）
                 └─ WorkingSetProjector    → 下一步 planner 上下文（投影）
  └─ QualityLoopStage → 改造为 Run 级评估：走 ScenarioAgentService 的同一入口，落 Run/Step + 预算 + 指标
```

四条边界（对应四条判据）：

1. **C1**：决策器只做「给定上下文 → 选动作 / 收尾 → 校验」，上下文从哪来由 `ContextPlanner` 决定。
2. **C2**：`RunState` 是唯一内存事实源，DB / 事件 / 工作集都是它的投影，投影方向单向。
3. **C3**：`TerminationPolicy` 是唯一出口，`UsageLedger` 是唯一记账处；新增预算维度只加一个 policy。
4. **C4**：加场景 = 加声明；加阶段能力 = 加 RunHandler / Projector；不改 `StepExecutor`。

## 6. 实施步骤

> 每阶段独立可发布、可回滚；上一阶段测试全绿才进下一阶段。

### P0　删掉空抽象（0.5–1 天）

- 做什么：四个 `WorkflowStrategy` 合成一个 `OrchestratorWorkersStrategy`（或直接让 `AgentLoop` 实现 `WorkflowStrategy`）；`profile.workflowStrategy()` 降级为纯标签并标注 `@Deprecated`；启动期一致性校验去掉对策略的强校验。
- 涉及文件：`agent/runtime/{ChainStrategy,RoutingStrategy,EvaluatorOptimizerStrategy,OrchestratorWorkersStrategy,AbstractLoopStrategy,WorkflowRunner}.java`、`AgentProfileConsistencyChecker.java`
- 完成判据：删掉 3 个类后 `.\mvnw.cmd test` 全绿（`WorkflowStrategyResumeTest` 保留且改指向合并后的类）；`AgentProfileConsistencyChecker` 启动不报错。

### P1　Loop 内核收口（3–5 天）

- 做什么：
  1. 提取 `RunState`（`steps` / `toolCalls` / `UsageLedger` / `decisions`），`run()` 改为 `while` + 单出口；
  2. 提取 `TerminationPolicy`，把 `checkInterruption` + 预算判断 + 守卫 + `finish` 的裁决收进一处，产出 `Termination(failureCode, status, output, error)`；
  3. 所有退出走 `finish(termination)`，记账在 `finish` 内部做一次。
- 涉及文件：`agent/runtime/AgentLoop.java`、新增 `RunState.java` / `TerminationPolicy.java` / `UsageLedger.java`
- 完成判据：`AgentLoop.run()` ≤ 60 行、`return` ≤ 2 处；`AgentLoopTest` / `AgentLoopTokenAccountingTest` / `AgentLoopBudgetFallbackTest` / `AgentLoopGuardTraceTest` / `AgentLoopToolApprovalTest` / `DefaultAgentRuntimeResumeTest` 全绿；`terminationReason` 字符串逐字不变。

### P2　轨迹单一事实源（3–5 天）

- 做什么：`RunState` 成为唯一事实源；新增 `TrajectoryProjector` 接口，`PersistentAgentRunListener` / 事件时间线 / 工作集三处改为从 `RunState` 投影；质量环取路径改为读 `RunState` 的写步骤，删掉 `WritePathExtractor.fromToolEvents` 调用。
- 涉及文件：`agent/persistence/PersistentAgentRunListener.java`、`agent/memory/WorkingMemoryAssembler.java`、`service/agent/pipeline/stage/QualityLoopStage.java`、`StructuredDecisionEngine.java`（重建 recent 那段）
- 完成判据：`resume` 与正常执行产出完全一致的 `RunState`（`DefaultAgentRuntimeResumeTest` 加一条断言）；手动跑一条「file 写盘 + 质量环」对话，质量环路径来源可追到具体 step index。

### P3　决策器瘦身（5–7 天）

- 做什么：把 `memoryView` / `legacy` / `shadow` / `working-set` 选择、token 账本、`budgetGuidance` 全部迁出到 `agent/context/ContextPlanner`；`StructuredDecisionEngine` 只保留「prompt 模板 + 结构化解析 + 一次修复 + 白名单/完成契约校验」；`agent.memory.mode` 与 `agent.context.mode` 合并为一个开关。
- 涉及文件：`agent/runtime/StructuredDecisionEngine.java`、新增 `agent/context/ContextPlanner.java`、`config/AgentMemoryProperties.java`、`config/AgentContextProperties.java`、`application.yaml`
- 完成判据：`StructuredDecisionEngine` ≤ 250 行；`StructuredDecisionEngineMemoryTest` / `StructuredDecisionEngineTokenBudgetHintTest` / `StructuredDecisionEngineUsageTest` 迁到 `ContextPlannerTest` 且全绿；`application.yaml` 里只剩一个上下文预算段。

### P4　评估归位（5–7 天）

- 做什么：`QualityLoopStage` 改为经 `ScenarioAgentService` 的同一入口执行（新增 `EVALUATOR` 风格的一次性 Run，或 `Run` 下挂 `EVALUATOR` span），使评估过程落 `agent_run` / `agent_run_step`、受 `agent.budget` 约束、进 `agent.runtime.*` 指标与 trace；`AgentQualityPolicy` 与质量环收敛为一套契约。
- 涉及文件：`service/agent/pipeline/stage/QualityLoopStage.java`、`service/agent/quality/AgentEvaluatorOptimizerService.java`、`agent/quality/*`、`agent/trace/*`
- 完成判据：跑一条带质量环的对话后，`SELECT count(*) FROM agent_run_step WHERE step_type='EVALUATOR'` > 0；`agent.runtime.tokens{scenario}` 包含评估消耗；监控页能看到评估段落。

### P5　可选：成本与首字延迟（按需）

- 做什么：预算加 `maxModelCalls` 维度（默认 12）；`AnswerPolicy` 支持流式（`chatClient...stream()`）使正文可增量推。
- 完成判据：新增预算耗尽能命中 `TOKEN_BUDGET` 之外的 `MODEL_CALL_BUDGET` 并按降级策略收尾；首字延迟对比改造前后各 10 次的 p50 记录下来。

## 7. 验收标准

| # | 验收标准 | 判定方式 | 对应步骤 |
|---|---|---|---|
| 1 | 给定重构后的代码，当执行 `.\mvnw.cmd test`，则 147 个测试类全绿、无 skip 增加 | 命令输出 | P0–P4 |
| 2 | 给定 `AgentEvalBaselineTest`，当跑 baseline 闸门，则 `status / failureCode / steps / toolCalls / tokens / degraded` 与改动前逐条一致 | `.\mvnw.cmd -Dtest=AgentEvalBaselineTest test` | P0–P4 |
| 3 | 给定任一场景声明，当启动应用，则 `AgentProfileConsistencyChecker` 与 `ScenarioFieldAudit` 不报未接线字段（3 个 deprecated 字段已删或已接线） | 启动日志 | P0 |
| 4 | 给定 `AgentLoop.run`，当其源码行数 ≤ 60 且 `return` ≤ 2，则 P1 达标 | 代码审查 + `AgentLoopTest` | P1 |
| 5 | 给定一条「file 写盘 + 质量环」对话，当查看质量环处理的文件路径来源，则能追到 `RunState` 中具体 step，不依赖事件正则 | 手工跑一轮 + 日志 | P2 |
| 6 | 给定带质量环的一轮对话，当查 `agent_run_step`，则 `step_type='EVALUATOR'` 有记录且 `agent.runtime.tokens` 含评估消耗 | SQL + `/actuator/metrics` | P4 |
| 7 | 给定一条 3 轮主聊天，当人工比对重构前后的 NDJSON 事件序列，则 route / step / text_delta 的类型与顺序一致 | 手工比对 | P0–P4 |

## 8. 风险与依赖

| 项 | 说明 | 应对 |
|---|---|---|
| 风险：P1 改动面大 | `AgentLoop` 被 10 个场景共用，一处记账/终止错了影响全部 | 按 P0→P1 单独发布；`terminationReason` 字符串保持不变，paper 五条链路的重试判断不受影响 |
| 风险：测试是唯一安全网 | 147 个测试类里真正端到端的少（`ChatTurnPipelineFlowTest`、`ScenarioAssemblySmokeTest`），多数是 fake 决策器 | 每阶段结束补一条「真模型跑一轮」的人工验收（P5 的延迟基线也是这么取） |
| 风险：P3 期间两套上下文共存 | 迁移中 legacy/working-set 会短暂三态 | 保留 `mode=legacy` 回滚开关到 P3 结束，验收通过后删 |
| 风险：P4 改变质量环的落库形态 | 监控页/看板按现有指标口径统计，新增 EVALUATOR 可能污染成功率 | 新指标单独命名；成功率分母继续只算主 Run |
| 依赖：Spring AI 2.1 的 Structured Output | P3 依赖 `responseEntity()` 行为不变 | 已由 `spring-ai-2-1-upgrade` 记录，不升级版本 |
| 依赖：paper 五条定时工作流 | 它们共用 `ScenarioAgentService` / `PaperAgentRuntimeAdapter` | P4 改入口前先回归这五条链路 |
| 未验证 | P5 的流式改动对 `MainChatAnswerPolicy` 的影响（Planner 一次出全文，改流式意味着要么拆出「合成器」角色，要么让 Planner 直接流式输出） | 实施前需单独出方案，不要顺手做 |

## 9. 不做什么

- 不引入图引擎 / LangGraph / SAA Graph 替代 `StepExecutor`
- 不改 NDJSON 事件协议，不改前端 `streamChat.ts`
- 不改 Flyway 已发布脚本；P4 若需新表/新列，新增 `V22__*.sql`
- 不重写 16 个 `ActionHandler`（P3 只动决策器与上下文边界）
- 不做多角色编排、不做长期记忆写回（属产品 P0，另立需求）
- 不为「架构好看」拆 `AgentRunRepository`（P2-2 只是建议，不在验收范围内）

## 10. 交付物

- [ ] 本计划确认后：`RunState` / `TerminationPolicy` / `UsageLedger`（P1）
- [ ] `ContextPlanner`（P3）
- [ ] 质量环 Run 化（P4）
- [ ] 迁移后测试调整（P0–P4）
- [ ] `docs/Agent Runtime运维与Profile规范.md` 同步：策略只剩一个、预算新增维度、评估落 Run
- [ ] `requirements.html` 已同步
